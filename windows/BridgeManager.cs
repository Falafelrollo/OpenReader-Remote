using System;
using System.IO;
using System.IO.Compression;
using System.Diagnostics;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Collections.Generic;
using System.Web.Script.Serialization;

namespace OpenReaderRemote {
static partial class Setup {
    const string ChannelUrl="https://github.com/Falafelrollo/OpenReader-Remote/releases/download/bridge-channel/bridge-channel.json";
    const string DownloadPrefix="https://github.com/Falafelrollo/OpenReader-Remote/releases/download/";
    const int MaxManifest=64*1024, MaxZip=1024*1024;
    static readonly Regex VersionPattern=new Regex(@"^[1-9][0-9]{0,2}\.(0|[1-9][0-9]{0,3})$");
    static readonly Regex FolderPattern=new Regex(@"^bridge-[1-9][0-9]{0,2}\.(0|[1-9][0-9]{0,3})(-[a-f0-9]{32})?$");
    static readonly string[] ModuleNames={"bridge.py","phone_stream.py","update_channel.py"};
    static string InstallRoot {get{return Path.Combine(Local,"OpenReaderRemote","setup");}}
    static string ManagerRoot {get{return Path.Combine(Local,"OpenReaderRemote","bridge-manager");}}
    static string StableExe {get{return Path.Combine(ManagerRoot,ExeName);}}
    static string PointerFile {get{return Path.Combine(ManagerRoot,"current.txt");}}
    static readonly object StateLock=new object(), KeyLock=new object();
    static string ManagerState="idle",ManagerMessage="Ready.",AvailableVersion=null;
    static long Now(){return (long)(DateTime.UtcNow-new DateTime(1970,1,1,0,0,0,DateTimeKind.Utc)).TotalSeconds;}
    static string CurrentProgramDir(){
        string name="bridge-"+BridgeVersion;
        if(File.Exists(PointerFile)){
            name=File.ReadAllText(PointerFile).Trim();
            if(!FolderPattern.IsMatch(name))throw new InvalidDataException("Invalid manager installation pointer.");
        }
        return Path.Combine(InstallRoot,name);
    }
    static string CurrentVersion(string dir){
        string v=Path.GetFileName(dir).Substring("bridge-".Length).Split('-')[0];
        if(Installed(dir)){
            string marker=File.ReadAllText(Path.Combine(dir,"installed.txt")).Trim();
            if(!VersionPattern.IsMatch(marker)||marker!=v)throw new InvalidDataException("Bridge version marker is invalid.");
        }
        return v;
    }
    static int CurrentCode(string dir){
        if(!Installed(dir))return BridgeCode;
        int code;
        if(!Int32.TryParse(File.ReadAllText(Path.Combine(dir,"version-code.txt")).Trim(),out code)||code<MinimumBridgeCode)throw new InvalidDataException("Bridge version code is invalid.");
        return code;
    }
    static void AtomicWrite(string path,string content){
        Directory.CreateDirectory(Path.GetDirectoryName(path));
        string temp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{
            File.WriteAllText(temp,content,new UTF8Encoding(false));
            if(File.Exists(path))File.Replace(temp,path,null);
            else File.Move(temp,path);
        }finally{if(File.Exists(temp))File.Delete(temp);}
    }
    static void SelectVersion(string dir){
        string parent=Path.GetDirectoryName(Path.GetFullPath(dir));
        string name=Path.GetFileName(dir);
        if(!String.Equals(parent,Path.GetFullPath(InstallRoot),StringComparison.OrdinalIgnoreCase)||!FolderPattern.IsMatch(name)||!Installed(dir))throw new InvalidDataException("Unrecognized bridge installation.");
        AtomicWrite(PointerFile,name);
    }
    static void InstallStableManager(){
        Directory.CreateDirectory(ManagerRoot);
        string source=Assembly.GetExecutingAssembly().Location;
        if(String.Equals(source,StableExe,StringComparison.OrdinalIgnoreCase))return;
        if(File.Exists(StableExe)){
            using(var h=SHA256.Create())using(var a=File.OpenRead(source))using(var b=File.OpenRead(StableExe))
                if(Convert.ToBase64String(h.ComputeHash(a))==Convert.ToBase64String(h.ComputeHash(b)))return;
        }
        string temp=StableExe+"."+Guid.NewGuid().ToString("N")+".tmp";
        try{File.Copy(source,temp,false);if(File.Exists(StableExe))File.Replace(temp,StableExe,null);else File.Move(temp,StableExe);}
        finally{if(File.Exists(temp))File.Delete(temp);}
    }
    static string ReadLimitedFile(string path,int max){
        using(var f=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.ReadWrite|FileShare.Delete))return Encoding.UTF8.GetString(ReadLimit(f,max));
    }
    static byte[] ReadLimit(Stream input,int maximum){
        byte[] buffer=new byte[8192];
        using(var output=new MemoryStream()){
            int n;
            while((n=input.Read(buffer,0,buffer.Length))>0){if(output.Length+n>maximum)throw new InvalidDataException("Response exceeds size limit.");output.Write(buffer,0,n);}
            return output.ToArray();
        }
    }
    static string EncodeJSON(object value){return new JavaScriptSerializer().Serialize(value);}
    static Dictionary<string,object> ReadObject(string path,int max){return Parse(ReadLimitedFile(path,max));}
    static string EnsureManagerKey(){
        lock(KeyLock){
            string path=Path.Combine(ManagerRoot,"manager.json");
            if(File.Exists(path)){
                string existing=TextValue(Get(ReadObject(path,4096),"key"));
                if(!Regex.IsMatch(existing,@"^[A-Za-z0-9_-]{32,128}$"))throw new InvalidDataException("Invalid local manager credential.");
                return existing;
            }
            byte[] raw=new byte[32];using(var rng=RandomNumberGenerator.Create())rng.GetBytes(raw);
            string key=Convert.ToBase64String(raw).TrimEnd('=').Replace('+','-').Replace('/','_');
            AtomicWrite(path,EncodeJSON(new{key=key}));
            return key;
        }
    }
    static string PairingKey(){
        string key=TextValue(Get(ReadObject(Path.Combine(Local,"OpenReaderRemote","pairing.json"),4096),"key"));
        if(!Regex.IsMatch(key,@"^[A-Za-z0-9_-]{32,128}$"))throw new InvalidDataException("OpenReader pairing is not ready.");
        return key;
    }
    // Require the exact managed process to own the loopback listening socket.
    [DllImport("iphlpapi.dll", SetLastError=true)]
    static extern uint GetExtendedTcpTable(IntPtr table,ref int length,bool sort,int family,int tableClass,uint reserved);
    static int ListenerPid(){return ListenerPidFor(8770);}
    static int ListenerPidFor(int requestedPort){
        int size=0;
        uint result=GetExtendedTcpTable(IntPtr.Zero,ref size,false,2,3,0);
        if(result!=122||size<4||size>4*1024*1024)return -1;
        IntPtr table=Marshal.AllocHGlobal(size);
        try{
            if(GetExtendedTcpTable(table,ref size,false,2,3,0)!=0)return -1;
            int count=Marshal.ReadInt32(table);
            if(count<0||count>(size-4)/24)return -1;
            int pid=0;
            for(int i=0;i<count;i++){
                int offset=4+i*24;
                int address=Marshal.ReadInt32(table,offset+4);
                int port=(Marshal.ReadByte(table,offset+8)<<8)|Marshal.ReadByte(table,offset+9);
                if(port==requestedPort){
                    // Reject wildcard or non-loopback, and ambiguous multiple listeners.
                    if(address!=0x0100007f||pid!=0)return -1;
                    pid=Marshal.ReadInt32(table,offset+20);
                }
            }
            return pid;
        }finally{Marshal.FreeHGlobal(table);}
    }
    static string PidFile(string dir){return Path.Combine(dir,"bridge-process.txt");}
    static Process OwnedBridge(string dir){
        try{
            string[] info=ReadLimitedFile(PidFile(dir),200).Split('|');if(info.Length!=2)return null;
            var p=Process.GetProcessById(Int32.Parse(info[0]));
            if(!p.HasExited&&p.StartTime.ToUniversalTime().Ticks.ToString()==info[1]&&String.Equals(p.MainModule.FileName,Python(dir),StringComparison.OrdinalIgnoreCase))return p;
            p.Dispose();
        }catch{}
        return null;
    }
    static bool Managed(string dir){
        if(!Installed(dir))return false;
        using(var p=OwnedBridge(dir))return p!=null&&ListenerPid()==p.Id;
    }
    static bool SameManaged(string dir,int pid,long started){
        using(var p=OwnedBridge(dir))return p!=null&&p.Id==pid&&p.StartTime.ToUniversalTime().Ticks==started&&ListenerPid()==pid;
    }
    static Dictionary<string,object> BridgeRequest(string path,object body){
        var req=(HttpWebRequest)WebRequest.Create("http://127.0.0.1:8770"+path);
        req.Proxy=null;req.AllowAutoRedirect=false;req.Timeout=3000;req.ReadWriteTimeout=3000;
        req.Headers["Authorization"]="Bearer "+PairingKey();req.Accept="application/json";
        if(body!=null){
            req.Method="POST";req.ContentType="application/json";
            byte[] bytes=Encoding.UTF8.GetBytes(EncodeJSON(body));req.ContentLength=bytes.Length;
            using(var stream=req.GetRequestStream())stream.Write(bytes,0,bytes.Length);
        }
        using(var response=(HttpWebResponse)req.GetResponse())using(var stream=response.GetResponseStream()){
            if(response.StatusCode!=HttpStatusCode.OK)throw new InvalidDataException("Bridge request failed.");
            return Parse(Encoding.UTF8.GetString(ReadLimit(stream,16384)));
        }
    }
    static bool Health(string dir){
        try{
            var r=BridgeRequest("/v1/bridge/health",null);
            return IsTrue(Get(r,"ok"))&&TextValue(Get(r,"version"))==CurrentVersion(dir);
        }catch{return false;}
    }
    static bool TryMaintenance(string action){
        try{
            var result=BridgeRequest("/v1/bridge/maintenance",new{managerKey=EnsureManagerKey(),action=action});
            object value=Get(result,"locked");
            if(!(value is bool))throw new InvalidDataException("Unexpected maintenance acknowledgement.");
            return (bool)value==(action=="lock");
        }catch(WebException e){
            var response=e.Response as HttpWebResponse;
            if(response!=null)using(response){if(response.StatusCode==HttpStatusCode.Conflict)return false;}
            throw new InvalidOperationException("The managed bridge did not acknowledge maintenance.");
        }
    }
    static void TryUnlock(){try{TryMaintenance("unlock");}catch{}}
    static string StartOwned(string dir){
        if(!Installed(dir))throw new InvalidOperationException("Install the bridge files first.");
        CurrentVersion(dir);CurrentCode(dir);EnsureManagerKey();
        using(var mutex=new Mutex(false,@"Local\OpenReaderRemoteSetupStart")){
            bool held=false;
            try{
                try{held=mutex.WaitOne(2500);}catch(AbandonedMutexException){held=true;}
                if(!held)throw new InvalidOperationException("Another setup is starting the bridge.");
                if(PortOpen()||ListenerPid()!=0){
                    if(Managed(dir)&&Health(dir))return "Managed bridge already running.";
                    if(IsBridge())return "Another OpenReader Remote bridge is running. Stop it yourself before starting this managed bridge; existing playback was not changed.";
                    throw new InvalidOperationException("Port 8770 is occupied or not verifiable. No processes were stopped.");
                }
                var psi=new ProcessStartInfo(Python(dir),"-B -X utf8 "+Quote(Script(dir))+" serve"){WorkingDirectory=dir,UseShellExecute=false,CreateNoWindow=true};
                using(var p=Process.Start(psi)){
                    string info=p.Id+"|"+p.StartTime.ToUniversalTime().Ticks;
                    bool healthy=false;
                    try{
                        var deadline=DateTime.UtcNow.AddSeconds(20);
                        while(DateTime.UtcNow<deadline){
                            if(p.HasExited)throw new InvalidOperationException("The bridge exited before verification.");
                            if(ListenerPid()==p.Id&&Health(dir)&&!p.HasExited){
                                AtomicWrite(PidFile(dir),info);healthy=true;return "Managed bridge "+CurrentVersion(dir)+" running on private loopback port 8770.";
                            }
                            Thread.Sleep(150);
                        }
                        throw new InvalidOperationException("Could not verify the new bridge.");
                    }finally{
                        // This process object belongs to the child we just launched.
                        if(!healthy)try{if(!p.HasExited){p.Kill();p.WaitForExit(5000);}}catch{}
                    }
                }
            }finally{if(held)mutex.ReleaseMutex();}
        }
    }
    // Legacy migration is available only for the known v2.18 wizard installation.
    // The old wizard wrote its exact pid and start time to this directory. Do not
    // adopt arbitrary Python processes, other ports or a manually started bridge.
    static string LegacyDir{get{return Path.Combine(InstallRoot,"bridge-2.18");}}
    static bool LegacyInstalled(string dir){
        return Installed(dir)&&File.ReadAllText(Path.Combine(dir,"installed.txt")).Trim()=="2.18";
    }
    static bool LegacyOwnedListener(string dir,int listener,out int pid,out long started){
        pid=0;started=0;
        if(!LegacyInstalled(dir)||listener<=0)return false;
        using(var p=OwnedBridge(dir)){
            if(p==null||p.Id!=listener)return false;
            pid=p.Id;started=p.StartTime.ToUniversalTime().Ticks;return true;
        }
    }
    static bool LegacyAuthenticated(){
        try{
            if(!IsBridge())return false;
            // The old wizard exposes this authenticated, upstream-independent endpoint.
            var result=BridgeRequest("/v1/update",null);
            return result.ContainsKey("available")&&Get(result,"available") is bool;
        }catch{return false;}
    }
    static bool TryLegacyIdentity(out int pid,out long started){
        pid=0;started=0;
        try{
            if(!LegacyOwnedListener(LegacyDir,ListenerPid(),out pid,out started))return false;
            return LegacyAuthenticated()&&SameManaged(LegacyDir,pid,started);
        }catch{return false;}
    }
    static bool SameLegacy(int pid,long started){
        int found;long stamp;
        return TryLegacyIdentity(out found,out stamp)&&found==pid&&stamp==started;
    }
    static bool LegacyCheckpointIdle(Dictionary<string,object> records,double now){
        // Only consider checkpoint timestamps, never display titles or document IDs.
        // Old bridges cannot expose a maintenance lock, so the confirm-and-wait
        // flow is conservative and does not claim to prove remote phone inactivity.
        double latest=0;
        foreach(var entry in records){
            var record=entry.Value as Dictionary<string,object>;
            if(record==null)return false;
            object updated=Get(record,"updated");
            if(!(updated is int)&&!(updated is long)&&!(updated is decimal)&&!(updated is double))return false;
            double stamp=Convert.ToDouble(updated,System.Globalization.CultureInfo.InvariantCulture);
            if(Double.IsNaN(stamp)||Double.IsInfinity(stamp)||stamp>now+5||stamp<0)return false;
            latest=Math.Max(latest,stamp);
        }
        return now-latest>=25;
    }
    static bool LegacyPlaybackIdle(){
        string file=Path.Combine(Local,"OpenReaderRemote","phone_positions.json");
        try{return !File.Exists(file)||LegacyCheckpointIdle(ReadObject(file,8*1024*1024),Now());}
        catch{return false;}
    }
    static void RestoreLegacyBridge(string dir){
        if(!LegacyInstalled(dir)||PortOpen()||ListenerPid()!=0)throw new InvalidOperationException("The legacy bridge could not be restored safely.");
        var psi=new ProcessStartInfo(Python(dir),"-B -X utf8 "+Quote(Script(dir))+" serve"){WorkingDirectory=dir,UseShellExecute=false,CreateNoWindow=true};
        using(var p=Process.Start(psi)){
            bool verified=false;
            try{
                var deadline=DateTime.UtcNow.AddSeconds(15);
                while(DateTime.UtcNow<deadline&&!p.HasExited){
                    if(ListenerPid()==p.Id&&LegacyAuthenticated()){
                        AtomicWrite(PidFile(dir),p.Id+"|"+p.StartTime.ToUniversalTime().Ticks);verified=true;return;
                    }
                    Thread.Sleep(150);
                }
                throw new InvalidOperationException("The previous bridge did not restart.");
            }finally{if(!verified)try{if(!p.HasExited){p.Kill();p.WaitForExit(5000);}}catch{}}
        }
    }
    static bool LegacyStartupEnabled(){
        try{
            using(var registry=Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run")){
                return registry!=null&&String.Equals(registry.GetValue("OpenReaderRemoteBridge") as string,Quote(Path.Combine(LegacyDir,ExeName))+" --start-bridge",StringComparison.OrdinalIgnoreCase);
            }
        }catch{return false;}
    }
    static string MigrateLegacyBridge(int pid,long started){
        string target=ProgramDir,old=LegacyDir;
        if(!Installed(target)||!SameLegacy(pid,started))throw new InvalidOperationException("The older verified bridge is no longer present. Nothing was stopped.");
        // Wait at least 22s from the confirmation so the phone can park its
        // paused stream, then check the last saved heartbeat is older than 25s.
        // If playback remains active, cancel rather than force the transition.
        DateTime earliest=DateTime.UtcNow.AddSeconds(22),deadline=DateTime.UtcNow.AddSeconds(90);
        for(;;){
            if(!SameLegacy(pid,started))throw new InvalidOperationException("The previous bridge changed. Nothing was stopped.");
            if(DateTime.UtcNow>=earliest&&LegacyPlaybackIdle())break;
            if(DateTime.UtcNow>=deadline)return "Migration cancelled: recent phone playback activity was still detected. Pause or stop phone playback and retry.";
            Thread.Sleep(1500);
        }
        using(var mutex=new Mutex(false,@"Local\OpenReaderRemoteSetupStart")){
            bool held=false,stopped=false,startedNew=false;
            try{
                try{held=mutex.WaitOne(2500);}catch(AbandonedMutexException){held=true;}
                if(!held)throw new InvalidOperationException("Another setup is starting a bridge; retry.");
                if(!SameLegacy(pid,started)||!LegacyPlaybackIdle())throw new InvalidOperationException("Previous bridge or playback activity changed; no process was stopped.");
                bool oldStartup=LegacyStartupEnabled();
                // Recheck identity immediately before stopping, while the shared
                // legacy-wizard start mutex prevents another wizard starting over it.
                using(var p=OwnedBridge(old)){
                    if(p==null||p.Id!=pid||p.StartTime.ToUniversalTime().Ticks!=started||ListenerPid()!=pid)throw new InvalidOperationException("The previous bridge changed. Nothing was stopped.");
                    p.Kill();
                    if(!p.WaitForExit(5000))throw new InvalidOperationException("The previous bridge did not stop.");
                }
                stopped=true;
                var result=StartOwned(target);
                if(!Managed(target)||!Health(target))throw new InvalidOperationException("The new manager bridge did not become healthy.");
                startedNew=true;TryUnlock();
                // Preserve an existing legacy startup preference, but never enable
                // new startup behavior or replace unrelated registry entries.
                if(oldStartup)try{Startup(true);}catch{}
                return "Migration complete. "+result+" Pairing and reading positions preserved.";
            }catch{
                if(stopped&&!startedNew&&!PortOpen()&&ListenerPid()==0){
                    try{RestoreLegacyBridge(old);}
                    catch{throw new InvalidOperationException("Migration failed and the previous bridge needs to be started from its old wizard.");}
                    throw new InvalidOperationException("New bridge failed to start; the previous wizard bridge was restored.");
                }
                throw;
            }finally{if(held)mutex.ReleaseMutex();}
        }
    }
    static void StopOwned(string dir){
        using(var p=OwnedBridge(dir)){
            if(p==null||ListenerPid()!=p.Id)throw new InvalidOperationException("The managed listener changed; no process was stopped.");
            p.Kill();
            if(!p.WaitForExit(5000))throw new InvalidOperationException("The managed bridge did not stop.");
        }
    }

    sealed class Release {
        public string Version,Hash,Tag;
        public int Code,Size;
    }
    static string Hash(byte[] bytes){using(var h=SHA256.Create())return BitConverter.ToString(h.ComputeHash(bytes)).Replace("-","").ToLowerInvariant();}
    static Release DecodeManifest(byte[] envelope,RSAParameters publicKey){
        if(envelope.Length>MaxManifest)throw new InvalidDataException("Signed manifest is oversized.");
        var doc=Parse(Encoding.UTF8.GetString(envelope));
        if(doc.Count!=2)throw new InvalidDataException("Invalid signed manifest envelope.");
        byte[] payload=Convert.FromBase64String(TextValue(Get(doc,"payload")));
        byte[] signature=Convert.FromBase64String(TextValue(Get(doc,"signature")));
        if(payload.Length==0||payload.Length>MaxManifest||signature.Length<256||signature.Length>1024)throw new InvalidDataException("Invalid signed manifest fields.");
        using(var verifier=new RSACryptoServiceProvider(new CspParameters(24))){
            verifier.PersistKeyInCsp=false;verifier.ImportParameters(publicKey);
            if(!verifier.VerifyData(payload,CryptoConfig.MapNameToOID("SHA256"),signature))throw new InvalidDataException("Bridge release signature is invalid.");
        }
        var p=Parse(new UTF8Encoding(false,true).GetString(payload));
        if(p.Count!=5)throw new InvalidDataException("Invalid bridge release payload.");
        var release=new Release{Version=TextValue(Get(p,"version")),Tag=TextValue(Get(p,"tag")),Hash=TextValue(Get(p,"sha256"))};
        if(!(Get(p,"versionCode") is int)||!(Get(p,"size") is int))throw new InvalidDataException("Invalid version or size.");
        release.Code=(int)Get(p,"versionCode");release.Size=(int)Get(p,"size");
        if(!VersionPattern.IsMatch(release.Version)||release.Tag!="v"+release.Version||!Regex.IsMatch(release.Hash,@"^[a-f0-9]{64}$")||release.Code<MinimumBridgeCode||release.Size<=0||release.Size>MaxZip)throw new InvalidDataException("Invalid bridge release identity.");
        return release;
    }
    static RSAParameters ReleaseKey(){
        using(var cert=new X509Certificate2(Convert.FromBase64String(BridgeReleaseKey.CertificateBase64)))
        using(var key=cert.PublicKey.Key as RSA){
            if(key==null)throw new InvalidDataException("Invalid release verifier key.");return key.ExportParameters(false);
        }
    }
    static bool TrustedUrl(Uri u){
        if(u==null||!u.IsAbsoluteUri||u.Scheme!="https"||!u.IsDefaultPort||u.UserInfo!=""||u.Fragment!="")return false;
        string host=u.Host.ToLowerInvariant();
        if(host=="github.com")return u.AbsolutePath.StartsWith("/Falafelrollo/OpenReader-Remote/releases/download/",StringComparison.Ordinal);
        return host=="release-assets.githubusercontent.com"||host=="objects.githubusercontent.com"||host=="github-releases.githubusercontent.com";
    }
    static byte[] Download(string url,int max){
        // The compiler targets the installed .NET Framework; explicitly require TLS 1.2 for GitHub.
        ServicePointManager.SecurityProtocol=SecurityProtocolType.Tls12;
        Uri u=new Uri(url);
        for(int hops=0;hops<5;hops++){
            if(!TrustedUrl(u))throw new InvalidDataException("Unexpected GitHub release address.");
            var req=(HttpWebRequest)WebRequest.Create(u);
            req.AllowAutoRedirect=false;req.Timeout=15000;req.ReadWriteTimeout=15000;req.Proxy=null;
            req.UserAgent="OpenReaderRemoteManager/2.0";
            using(var response=(HttpWebResponse)req.GetResponse()){
                int code=(int)response.StatusCode;
                if(code==301||code==302||code==303||code==307||code==308){
                    string next=response.Headers["Location"];
                    if(String.IsNullOrEmpty(next))throw new InvalidDataException("Missing release redirect.");
                    u=new Uri(u,next);continue;
                }
                if(code!=200||response.ContentLength>max)throw new InvalidDataException("Unexpected GitHub release response.");
                using(var stream=response.GetResponseStream())return ReadLimit(stream,max);
            }
        }
        throw new InvalidDataException("Too many release redirects.");
    }
    static Release FetchRelease(){return DecodeManifest(Download(ChannelUrl,MaxManifest),ReleaseKey());}
    static bool IsNewer(Release release,string dir){
        return IsNewerThan(release,CurrentVersion(dir),CurrentCode(dir));
    }
    static bool IsNewerThan(Release release,string current,int code){
        int order=new System.Version(release.Version).CompareTo(new System.Version(current));
        if(order==0&&release.Code==code)return false;
        if(order<0&&release.Code<code)return false;
        if(order<=0||release.Code<=code)throw new InvalidDataException("Non-monotonic signed bridge release.");
        return true;
    }
    static Dictionary<string,byte[]> ValidateZip(byte[] data){
        if(data.Length>MaxZip)throw new InvalidDataException("Bridge ZIP is oversized.");
        var result=new Dictionary<string,byte[]>(StringComparer.Ordinal);long total=0;
        using(var memory=new MemoryStream(data,false))
        using(var zip=new ZipArchive(memory,ZipArchiveMode.Read,false)){
            if(zip.Entries.Count!=ModuleNames.Length)throw new InvalidDataException("Unexpected bridge files.");
            foreach(var entry in zip.Entries){
                if(Array.IndexOf(ModuleNames,entry.FullName)<0||result.ContainsKey(entry.FullName)||entry.Length<=0||entry.Length>512*1024)throw new InvalidDataException("Unexpected bridge file.");
                byte[] bytes;using(var input=entry.Open())bytes=ReadLimit(input,512*1024);
                if(bytes.Length!=entry.Length)throw new InvalidDataException("Bridge file length mismatch.");
                total+=bytes.Length;if(total>MaxZip)throw new InvalidDataException("Bridge ZIP expands beyond limit.");
                result.Add(entry.FullName,bytes);
            }
        }
        return result;
    }
    static string PrepareCandidate(Release release){
        byte[] zip=Download(DownloadPrefix+release.Tag+"/OpenReader-Bridge.zip",MaxZip);
        if(zip.Length!=release.Size||Hash(zip)!=release.Hash)throw new InvalidDataException("Bridge package failed verification.");
        var files=ValidateZip(zip);
        string dir=Path.Combine(InstallRoot,"bridge-"+release.Version+"-"+Guid.NewGuid().ToString("N"));
        // Unpack our bundled runtime into a new immutable version folder, never into
        // the running installation. Overlay only the exact signed Python modules.
        Extract(dir);
        foreach(var entry in files)File.WriteAllBytes(Path.Combine(dir,entry.Key),entry.Value);
        File.WriteAllText(Path.Combine(dir,"installed.txt"),release.Version);
        File.WriteAllText(Path.Combine(dir,"version-code.txt"),release.Code.ToString());
        string probe="import sys,pathlib; sys.path.insert(0,str(pathlib.Path.cwd())); import bridge,phone_stream,update_channel; assert callable(bridge.main)";
        string isolated=Path.Combine(dir,"isolated-verification");
        var env=new Dictionary<string,string>{{"LOCALAPPDATA",Path.Combine(isolated,"local")},{"APPDATA",Path.Combine(isolated,"roaming")}};
        if(Py(dir,"-c "+Quote(probe),20,null,env).Code!=0)throw new InvalidDataException("Candidate bridge import check failed.");
        return dir;
    }
    static void SetManagerState(string state,string available,string message){
        lock(StateLock){ManagerState=state;AvailableVersion=available;ManagerMessage=message;}
    }
    static bool PublishManagerStatus(){
        string dir=ProgramDir;bool managed=Managed(dir);
        lock(StateLock){
            AtomicWrite(Path.Combine(ManagerRoot,"status.json"),EncodeJSON(new{
                updated=Now(),version=CurrentVersion(dir),managed=managed,state=ManagerState,availableVersion=AvailableVersion,message=ManagerMessage
            }));
        }
        return managed;
    }
    static void ExpireManagerStatus(){
        try{
            lock(StateLock){AtomicWrite(Path.Combine(ManagerRoot,"status.json"),EncodeJSON(new{
                updated=0,version=CurrentVersion(ProgramDir),managed=false,state="idle",availableVersion=(string)null,message="Manager is not running."
            }));}
        }catch{}
    }
    sealed class UpdateRequest {public string Id,Action,Version;}
    static UpdateRequest DecodeRequest(Dictionary<string,object> doc,long now,string last){
        string id=TextValue(Get(doc,"id")),action=TextValue(Get(doc,"action")),version=TextValue(Get(doc,"version"));
        long created;
        object raw=Get(doc,"created");
        if(!(raw is int)&&!(raw is long)&&!(raw is decimal)&&!(raw is double))return null;
        if(!Int64.TryParse(Convert.ToString(raw,System.Globalization.CultureInfo.InvariantCulture).Split('.')[0],out created))return null;
        if(!Regex.IsMatch(id,@"^[a-f0-9]{16,64}$")||id==last||created<now-300||created>now+5||
            (action!="check"&&action!="install")||(action=="install"&&!VersionPattern.IsMatch(version)))return null;
        return new UpdateRequest{Id=id,Action=action,Version=version};
    }
    static UpdateRequest ReadRequest(ref string last){
        string request=Path.Combine(ManagerRoot,"request.json"),handled=Path.Combine(ManagerRoot,"last-request.txt");
        if(!File.Exists(request))return null;
        if(last==""&&File.Exists(handled))last=ReadLimitedFile(handled,128).Trim();
        var parsed=DecodeRequest(ReadObject(request,4096),Now(),last);
        if(parsed==null)return null;
        // Publish the busy state before consuming the exact ID. The bridge will not
        // accept a second request from a phone while this operation is reserved.
        SetManagerState("checking",parsed.Action=="install"?parsed.Version:null,"Checking requested signed bridge release.");
        if(!PublishManagerStatus())return null;
        var current=DecodeRequest(ReadObject(request,4096),Now(),last);
        if(current==null||current.Id!=parsed.Id||current.Action!=parsed.Action||current.Version!=parsed.Version){
            SetManagerState("idle",null,"Bridge request changed. Check again.");
            return null;
        }
        AtomicWrite(handled,parsed.Id);last=parsed.Id;
        return parsed;
    }
    static void UpdateOwnedBridge(string target){
        string old=ProgramDir;
        if(!VersionPattern.IsMatch(target)||!Managed(old))throw new InvalidOperationException("Only a running manager-owned bridge can be updated.");
        int pid;long started;
        using(var p=OwnedBridge(old)){if(p==null)throw new InvalidOperationException("The managed bridge stopped.");pid=p.Id;started=p.StartTime.ToUniversalTime().Ticks;}
        SetManagerState("checking",target,"Verifying signed bridge update.");
        var release=FetchRelease();
        if(release.Version!=target||!IsNewer(release,old))throw new InvalidDataException("The confirmed release changed. Check again before installing.");
        string candidate=PrepareCandidate(release);
        SetManagerState("waiting",target,"Waiting for phone playback and background downloads to pause.");
        bool locked=false,stopped=false,committed=false;
        try{
            DateTime deadline=DateTime.UtcNow.AddMinutes(5);
            while(DateTime.UtcNow<deadline){
                if(!SameManaged(old,pid,started))throw new InvalidOperationException("The managed bridge changed; update cancelled.");
                if(TryMaintenance("lock")){locked=true;break;}
                Thread.Sleep(2000);
            }
            if(!locked)throw new TimeoutException("Playback or downloads did not become idle within five minutes. Check and confirm the update again.");
            if(!SameManaged(old,pid,started))throw new InvalidOperationException("The managed bridge changed; update cancelled.");
            SetManagerState("installing",target,"Restarting only the managed bridge.");
            if(!PublishManagerStatus())throw new InvalidOperationException("The managed bridge changed; update cancelled.");
            StopOwned(old);stopped=true;locked=false;
            StartOwned(candidate);
            if(!Managed(candidate)||!Health(candidate))throw new InvalidOperationException("Updated bridge health check failed.");
            SelectVersion(candidate);committed=true;TryUnlock();
            SetManagerState("complete",null,"Bridge "+release.Version+" installed and verified.");
        }catch{
            if(locked&&!stopped&&SameManaged(old,pid,started))TryUnlock();
            if(stopped&&!committed){
                try{
                    if(Managed(candidate)){
                        if(!TryMaintenance("lock"))throw new InvalidOperationException("Candidate bridge started playback; rollback deferred to PC manager.");
                        StopOwned(candidate);
                    }
                    if(PortOpen()||ListenerPid()!=0)throw new InvalidOperationException("A listener is present; automatic rollback will not stop it.");
                    StartOwned(old);
                    if(!Managed(old)||!Health(old))throw new InvalidOperationException("Previous bridge health check failed.");
                    SelectVersion(old);TryUnlock();
                    SetManagerState("error",null,"Update failed; previous bridge restored.");
                }catch{SetManagerState("error",null,"Update failed; automatic rollback needs PC attention.");}
            }
            throw;
        }
    }

    static readonly string[] RequiredScopes={"reader:read","reader:control","documents:read","documents:write","audio:generate","offline_access"};
    sealed class AuthorizationState{
        public string Status;
        public List<string> Missing=new List<string>();
        public bool PlaybackAuthorized;
    }
    static AuthorizationState UnknownAuthorization(){return new AuthorizationState{Status="unknown"};}
    static AuthorizationState MissingAuthorization(){return new AuthorizationState{Status="missing",Missing=new List<string>(RequiredScopes),PlaybackAuthorized=false};}
    static AuthorizationState ParseAuthorization(Dictionary<string,object> doc){
        string status=TextValue(Get(doc,"status"));
        if(status!="ready"&&status!="missing"&&status!="upgrade_required")return UnknownAuthorization();
        var result=new AuthorizationState{Status=status,PlaybackAuthorized=IsTrue(Get(doc,"playbackAuthorized"))};
        // Accept only bounded scope identifiers from the authenticated bridge; future signed bridge releases may add permissions. Never display arbitrary server-supplied text.
        var raw=Get(doc,"missingScopes") as object[];
        if(raw==null||raw.Length>20)return UnknownAuthorization();
        foreach(object value in raw){
            string scope=TextValue(value);
            if(!Regex.IsMatch(scope,@"^[a-z][a-z0-9_.:-]{0,79}$"))return UnknownAuthorization();
            if(!result.Missing.Contains(scope))result.Missing.Add(scope);
        }
        result.Missing.Sort(StringComparer.Ordinal);
        if(status=="ready"&&result.Missing.Count!=0)return UnknownAuthorization();
        if(status=="upgrade_required"&&result.Missing.Count==0)return UnknownAuthorization();
        if(status=="missing"&&result.Missing.Count==0)return MissingAuthorization();
        return result;
    }
    static AuthorizationState LegacyAuthorization(string path){
        if(!File.Exists(path))return MissingAuthorization();
        try{
            var doc=ReadObject(path,64*1024);
            if(String.IsNullOrEmpty(TextValue(Get(doc,"access_token"))))return MissingAuthorization();
            object raw=Get(doc,"scope");
            if(raw!=null&&!(raw is string))return UnknownAuthorization();
            string scope=TextValue(raw);
            // Older grants have no scope metadata. Preserve their ordinary playback
            // access and ask only about the new book-specific voice permission.
            var known=new HashSet<string>(String.IsNullOrWhiteSpace(scope)?
                new[]{"reader:read","reader:control","documents:read","audio:generate","offline_access"}:
                scope.Split((char[])null,StringSplitOptions.RemoveEmptyEntries),StringComparer.Ordinal);
            var result=new AuthorizationState{Status="ready",PlaybackAuthorized=true};
            foreach(string required in RequiredScopes)if(!known.Contains(required)){
                result.Missing.Add(required);
                if(required!="documents:write")result.PlaybackAuthorized=false;
            }
            if(result.Missing.Count>0)result.Status="upgrade_required";
            result.Missing.Sort(StringComparer.Ordinal);return result;
        }catch{return UnknownAuthorization();}
    }
    static AuthorizationState ReadAuthorization(string dir){
        if(!Installed(dir))return UnknownAuthorization();
        bool old=CurrentVersion(dir)=="2.22";
        string oldGrant=Path.Combine(Local,"OpenReaderRemote","oauth.json");
        // A manually started listener is not ours: do not inspect or reauthorize it.
        bool managed=Managed(dir);
        if(managed){
            try{return ParseAuthorization(BridgeRequest("/v1/bridge/authorization",null));}
            catch(WebException e){
                var response=e.Response as HttpWebResponse;
                if(response!=null){using(response){if(old&&response.StatusCode==HttpStatusCode.NotFound)return LegacyAuthorization(oldGrant);}}
                return UnknownAuthorization();
            }catch{return UnknownAuthorization();}
        }
        if(PortOpen()||ListenerPid()!=0)return UnknownAuthorization();
        if(old)return LegacyAuthorization(oldGrant);
        try{
            var result=Bridge(dir,"auth-status",15);
            return result.Code==0?ParseAuthorization(Parse(result.Out)):UnknownAuthorization();
        }catch{return UnknownAuthorization();}
    }
    static string AuthorizationSignature(AuthorizationState info){
        var required=new List<string>(RequiredScopes);required.Sort(StringComparer.Ordinal);
        var missing=new List<string>(info.Missing);missing.Sort(StringComparer.Ordinal);
        return String.Join("|",required.ToArray())+":"+String.Join("|",missing.ToArray());
    }
    static bool ShouldOfferAuthorization(AuthorizationState info,string prior){
        return (info.Status=="missing"||info.Status=="upgrade_required")&&info.Missing.Count>0&&AuthorizationSignature(info)!=prior;
    }
    static bool ManagerSelfTest(string root){
        // Isolated fixture: no production process, credential or startup access.
        try{
            if(!TrustedUrl(new Uri(ChannelUrl))||!TrustedUrl(new Uri("https://release-assets.githubusercontent.com/file?x=y"))||
                TrustedUrl(new Uri("https://github.com/other/project/releases/download/file"))||
                TrustedUrl(new Uri("https://release-assets.githubusercontent.com.evil.example/file"))||
                TrustedUrl(new Uri("http://release-assets.githubusercontent.com/file")))return false;
            using(var rsa=new RSACryptoServiceProvider(2048,new CspParameters(24))){
                rsa.PersistKeyInCsp=false;
                byte[] payload=Encoding.UTF8.GetBytes(EncodeJSON(new{version="2.23",versionCode=27,sha256=new string('a',64),size=10,tag="v2.23"}));
                byte[] signature=rsa.SignData(payload,CryptoConfig.MapNameToOID("SHA256"));
                Func<byte[],byte[],byte[]> wrap=(a,b)=>Encoding.UTF8.GetBytes(EncodeJSON(new{payload=Convert.ToBase64String(a),signature=Convert.ToBase64String(b)}));
                var release=DecodeManifest(wrap(payload,signature),rsa.ExportParameters(false));
                if(release.Version!="2.23"||release.Code!=27||!IsNewerThan(release,"2.22",26)||IsNewerThan(release,"2.23",27)||IsNewerThan(release,"2.24",28))return false;
                byte[] bad=(byte[])payload.Clone();bad[0]^=1;
                try{DecodeManifest(wrap(bad,signature),rsa.ExportParameters(false));return false;}catch(InvalidDataException){}
                byte[] wrong=Encoding.UTF8.GetBytes(EncodeJSON(new{version="2.23",versionCode=27,sha256=new string('a',64),size=10,tag="v2.24"}));
                try{DecodeManifest(wrap(wrong,rsa.SignData(wrong,CryptoConfig.MapNameToOID("SHA256"))),rsa.ExportParameters(false));return false;}catch(InvalidDataException){}
            }
            Func<string[],byte[]> pack=names=>{
                using(var memory=new MemoryStream()){
                    using(var z=new ZipArchive(memory,ZipArchiveMode.Create,true))foreach(string n in names)
                        using(var output=z.CreateEntry(n).Open()){byte[] raw=Encoding.UTF8.GetBytes("# test\n");output.Write(raw,0,raw.Length);}
                    return memory.ToArray();
                }
            };
            if(ValidateZip(pack(ModuleNames)).Count!=3)return false;
            foreach(string[] names in new[]{new[]{"bridge.py","phone_stream.py","../update_channel.py"},new[]{"bridge.py","bridge.py","update_channel.py"},new[]{"bridge.py","phone_stream.py","unexpected.py"}})
                try{ValidateZip(pack(names));return false;}catch(InvalidDataException){}
            string rid=new string('b',32);
            var req=Parse(EncodeJSON(new{id=rid,action="install",version="2.23",created=Now()}));
            if(DecodeRequest(req,Now(),"")==null||DecodeRequest(req,Now(),rid)!=null||DecodeRequest(req,Now()+301,"")!=null)return false;
            req["version"]="../../other";if(DecodeRequest(req,Now(),"")!=null)return false;
            // Compatibility and prompt eligibility: a manager upgrade does not obsolete
            // the prior managed bridge version or re-prompt for an unchanged missing grant.
            string oldDir=Path.Combine(root,"bridge-2.22");
            Directory.CreateDirectory(Path.Combine(oldDir,"python"));
            File.WriteAllText(Python(oldDir),"fixture");
            foreach(string module in ModuleNames)File.WriteAllText(Path.Combine(oldDir,module),"# fixture");
            File.WriteAllText(Path.Combine(oldDir,"installed.txt"),"2.22");
            File.WriteAllText(Path.Combine(oldDir,"version-code.txt"),"26");
            if(!Installed(oldDir)||CurrentVersion(oldDir)!="2.22"||CurrentCode(oldDir)!=26)return false;
            using(var oldSigner=new RSACryptoServiceProvider(2048,new CspParameters(24))){
                oldSigner.PersistKeyInCsp=false;
                byte[] payload=Encoding.UTF8.GetBytes(EncodeJSON(new{version="2.22",versionCode=26,sha256=new string('a',64),size=10,tag="v2.22"}));
                byte[] envelope=Encoding.UTF8.GetBytes(EncodeJSON(new{payload=Convert.ToBase64String(payload),signature=Convert.ToBase64String(oldSigner.SignData(payload,CryptoConfig.MapNameToOID("SHA256")))}));
                var oldRelease=DecodeManifest(envelope,oldSigner.ExportParameters(false));
                if(IsNewer(oldRelease,oldDir))return false;
            }
            var readyAuth=ParseAuthorization(Parse(EncodeJSON(new{status="ready",missingScopes=new string[0],playbackAuthorized=true})));
            if(readyAuth.Status!="ready"||ShouldOfferAuthorization(readyAuth,""))return false;
            var missingAuth=ParseAuthorization(Parse(EncodeJSON(new{status="missing",missingScopes=RequiredScopes,playbackAuthorized=false})));
            if(!ShouldOfferAuthorization(missingAuth,"")||ShouldOfferAuthorization(missingAuth,AuthorizationSignature(missingAuth)))return false;
            var voiceAuth=ParseAuthorization(Parse(EncodeJSON(new{status="upgrade_required",missingScopes=new[]{"documents:write"},playbackAuthorized=true})));
            if(!ShouldOfferAuthorization(voiceAuth,AuthorizationSignature(missingAuth))||ShouldOfferAuthorization(voiceAuth,AuthorizationSignature(voiceAuth))||!voiceAuth.PlaybackAuthorized)return false;
            var otherAuth=ParseAuthorization(Parse(EncodeJSON(new{status="upgrade_required",missingScopes=new[]{"audio:generate"},playbackAuthorized=false})));
            if(!ShouldOfferAuthorization(otherAuth,AuthorizationSignature(voiceAuth)))return false;
            var unknownAuth=ParseAuthorization(Parse(EncodeJSON(new{status="unknown",missingScopes=new string[0],playbackAuthorized=false})));
            var futureScope=ParseAuthorization(Parse(EncodeJSON(new{status="upgrade_required",missingScopes=new[]{"documents:future"},playbackAuthorized=true})));
            var unexpectedScope=ParseAuthorization(Parse(EncodeJSON(new{status="upgrade_required",missingScopes=new[]{"bad\nmessage"},playbackAuthorized=false})));
            if(ShouldOfferAuthorization(unknownAuth,"")||ShouldOfferAuthorization(unexpectedScope,"")||!ShouldOfferAuthorization(futureScope,AuthorizationSignature(voiceAuth)))return false;
            string grant=Path.Combine(root,"fixture-grant.json");
            if(!ShouldOfferAuthorization(LegacyAuthorization(grant),""))return false;
            File.WriteAllText(grant,EncodeJSON(new{access_token="fixture"}));
            var legacy=LegacyAuthorization(grant);
            if(legacy.Status!="upgrade_required"||!legacy.PlaybackAuthorized||AuthorizationSignature(legacy)!=AuthorizationSignature(voiceAuth))return false;
            File.WriteAllText(grant,EncodeJSON(new{access_token="fixture",scope=String.Join(" ",RequiredScopes)}));
            if(LegacyAuthorization(grant).Status!="ready")return false;
            var idleRecords=Parse("{\"doc\":{\"updated\":100}}");
            if(!LegacyCheckpointIdle(idleRecords,125)||LegacyCheckpointIdle(idleRecords,106)||LegacyCheckpointIdle(Parse("{\"doc\":{\"updated\":\"invalid\"}}"),125))return false;
            if(!LegacyCheckpointIdle(Parse("{}"),125))return false;
            string legacyFixture=Path.Combine(root,"legacy-fixture");
            Directory.CreateDirectory(Path.Combine(legacyFixture,"python"));
            File.WriteAllText(Python(legacyFixture),"fixture");
            foreach(string module in ModuleNames)File.WriteAllText(Path.Combine(legacyFixture,module),"# fixture");
            File.WriteAllText(Path.Combine(legacyFixture,"installed.txt"),"2.18");
            int legacyPid;long legacyStamp;
            if(LegacyOwnedListener(legacyFixture,0,out legacyPid,out legacyStamp)||LegacyOwnedListener(legacyFixture,Process.GetCurrentProcess().Id,out legacyPid,out legacyStamp))return false;
            File.WriteAllText(PidFile(legacyFixture),Process.GetCurrentProcess().Id+"|"+Process.GetCurrentProcess().StartTime.ToUniversalTime().Ticks);
            if(LegacyOwnedListener(legacyFixture,Process.GetCurrentProcess().Id,out legacyPid,out legacyStamp))return false; // wrong executable even with matching PID and timestamp
            if(ReleaseKey().Modulus.Length<256)return false;
            var listener=new System.Net.Sockets.TcpListener(IPAddress.Loopback,0);
            listener.Start();
            try{
                int port=((IPEndPoint)listener.LocalEndpoint).Port;
                bool matched=false;
                for(int i=0;i<15;i++){if(ListenerPidFor(port)==Process.GetCurrentProcess().Id){matched=true;break;}Thread.Sleep(40);}
                if(!matched)return false;
            }finally{listener.Stop();}
            string marker=Path.Combine(root,"fixture-atomic.json");AtomicWrite(marker,"one");AtomicWrite(marker,"two");if(File.ReadAllText(marker)!="two")return false;
            return true;
        }catch{return false;}
    }
}
}
