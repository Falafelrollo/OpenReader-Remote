using System;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Diagnostics;
using System.Drawing;
using System.Net;
using System.Net.Sockets;
using System.Collections.Generic;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;
using System.Web.Script.Serialization;
using Microsoft.Win32;

namespace OpenReaderRemote {
static partial class Setup {
    const string Version="2.10", ExeName="OpenReader-Remote-Setup.exe";
    const int MinimumBridgeCode=26;
    static string Local { get { return Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData); } }
    static string ProgramDir { get { return CurrentProgramDir(); } }
    static string Python(string dir) { return Path.Combine(dir,"python","python.exe"); }
    static string Script(string dir) { return Path.Combine(dir,"bridge.py"); }
    static string Installer(string dir) { return StableExe; }
    static string Quote(string s) { return "\""+s.Replace("\"","\\\"")+"\""; }
        static Dictionary<string,object> Dict(object o) {
        return o as Dictionary<string,object> ?? new Dictionary<string,object>();
    }
    static object Get(Dictionary<string,object> d,string name) {
        object value; return d.TryGetValue(name,out value)?value:null;
    }
    static string TextValue(object value) { return value as string ?? ""; }
    static bool IsTrue(object o) { return o is bool && (bool)o; }
    static Dictionary<string,object> Parse(string s) {
        if(String.IsNullOrWhiteSpace(s)||s.Trim()=="null") return new Dictionary<string,object>();
        var d=new JavaScriptSerializer().DeserializeObject(s) as Dictionary<string,object>;
        if(d==null) throw new InvalidDataException("Unexpected JSON response.");
        return d;
    }
    static string TailPath() {
        foreach(string root in new[]{Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),Environment.GetEnvironmentVariable("ProgramW6432"),Environment.GetEnvironmentVariable("ProgramFiles(x86)")}) {
            if(String.IsNullOrEmpty(root)) continue;
            string file=Path.Combine(root,"Tailscale","tailscale.exe"); if(File.Exists(file))return file;
        }
        throw new InvalidOperationException("Install Tailscale and sign in first.");
    }
    sealed class Result { public int Code; public string Out,Err; }
    static Result Run(string file,string args,string dir,int seconds,Action<string> progress=null,Dictionary<string,string> vars=null) {
        var psi=new ProcessStartInfo(file,args) {WorkingDirectory=dir,UseShellExecute=false,CreateNoWindow=true,RedirectStandardOutput=true,RedirectStandardError=true,StandardOutputEncoding=Encoding.UTF8,StandardErrorEncoding=Encoding.UTF8};
        if(vars!=null) foreach(var v in vars)psi.EnvironmentVariables[v.Key]=v.Value;
        var o=new StringBuilder();var e=new StringBuilder();
        using(var p=new Process {StartInfo=psi}) {
            p.OutputDataReceived+=(s,a)=>{if(a.Data!=null){lock(o)o.AppendLine(a.Data);if(progress!=null)progress(a.Data);}};
            p.ErrorDataReceived+=(s,a)=>{if(a.Data!=null){lock(e)e.AppendLine(a.Data);}};
            p.Start();p.BeginOutputReadLine();p.BeginErrorReadLine();
            if(!p.WaitForExit(seconds*1000)){try{p.Kill();}catch{} throw new TimeoutException("The step timed out. Try again.");}
            p.WaitForExit();return new Result {Code=p.ExitCode,Out=o.ToString(),Err=e.ToString()};
        }
    }
    static Result Py(string dir,string args,int seconds,Action<string> progress=null,Dictionary<string,string> vars=null) {
        return Run(Python(dir),"-B -X utf8 "+args,dir,seconds,progress,vars);
    }
    static Result Bridge(string dir,string cmd,int timeout,Action<string> progress=null) {
        return Py(dir,Quote(Script(dir))+" "+cmd,timeout,progress);
    }
    static bool Installed(string dir) {
        return File.Exists(Path.Combine(dir,"installed.txt"))&&File.Exists(Python(dir))&&File.Exists(Script(dir))&&File.Exists(Path.Combine(dir,"phone_stream.py"))&&File.Exists(Path.Combine(dir,"update_channel.py"));
    }
    static void Extract(string dest) {
        string basePath=Path.GetFullPath(dest).TrimEnd(Path.DirectorySeparatorChar)+Path.DirectorySeparatorChar;
        Directory.CreateDirectory(dest);
        using(var stream=Assembly.GetExecutingAssembly().GetManifestResourceStream("OpenReaderRemote.Payload")) {
            if(stream==null)throw new InvalidDataException("Bundled runtime missing.");
            using(var zip=new ZipArchive(stream,ZipArchiveMode.Read,false)) {
                foreach(var entry in zip.Entries) {
                    string path=Path.GetFullPath(Path.Combine(dest,entry.FullName.Replace('/',Path.DirectorySeparatorChar)));
                    if(!path.StartsWith(basePath,StringComparison.OrdinalIgnoreCase))throw new InvalidDataException("Unsafe archive path.");
                    if(String.IsNullOrEmpty(entry.Name)){Directory.CreateDirectory(path);continue;}
                    Directory.CreateDirectory(Path.GetDirectoryName(path));
                    using(var input=entry.Open())using(var output=new FileStream(path,FileMode.CreateNew,FileAccess.Write,FileShare.None)){input.CopyTo(output);}
                }
            }
        }
        File.WriteAllText(Path.Combine(dest,"installed.txt"),BridgeVersion);
        File.WriteAllText(Path.Combine(dest,"version-code.txt"),BridgeCode.ToString());
    }
    // The previously distributed setup labelled the 2.72 payload as 2.55.
    // Recognize only that known mismatch; don't replace a healthy older install.
    static bool MispackagedBridge(string dir) {
        if(!Installed(dir)||CurrentVersion(dir)!="2.55"||CurrentCode(dir)!=59)return false;
        string source=ReadLimitedFile(Script(dir),1024*1024);
        return PayloadIdentity(source,"2.72",76);
    }
    static bool PayloadIdentity(string source,string version,int code) {
        return Regex.IsMatch(source,@"(?m)^BRIDGE_VERSION[ \t]*=[ \t]*"""+Regex.Escape(version)+@"""[ \t]*\r?$")
            && Regex.IsMatch(source,@"(?m)^BRIDGE_VERSION_CODE[ \t]*=[ \t]*"+code.ToString(System.Globalization.CultureInfo.InvariantCulture)+@"[ \t]*\r?$");
    }
    static void Install() {
        using(var mutex=new Mutex(false,@"Local\OpenReaderRemoteSetupStart")) {
            bool held=false;
            try {
                try{held=mutex.WaitOne(2500);}catch(AbandonedMutexException){held=true;}
                if(!held)throw new InvalidOperationException("Another setup is starting the bridge.");
                string dir=ProgramDir;
                bool repair=MispackagedBridge(dir);
                string target=dir;
                if(repair){
                    // Never switch away from a running process, or install an older payload.
                    using(var owned=OwnedBridge(dir))if(owned!=null)
                        throw new InvalidOperationException("Stop the managed bridge before repairing.");
                    // A legacy wizard can remain running until the explicit migration step.
                    int legacyPid;long legacyStarted;
                    if((PortOpen()||ListenerPid()!=0)&&!TryLegacyIdentity(out legacyPid,out legacyStarted))
                        throw new InvalidOperationException("An existing listener is running. Stop it yourself before repairing; no processes were stopped.");
                    if(BridgeCode<76)throw new InvalidOperationException("A newer setup is required to repair this bridge.");
                    target=Path.Combine(InstallRoot,"bridge-"+BridgeVersion+"-"+Guid.NewGuid().ToString("N"));
                }
                bool select=repair||!Installed(dir);
                if(select) {
                    if(Directory.Exists(target))throw new IOException("An incomplete installation exists. Use a fresh manager installation folder rather than replacing files.");
                    Directory.CreateDirectory(Path.GetDirectoryName(target));
                    string stage=target+"-staging-"+Guid.NewGuid().ToString("N");
                    Extract(stage);
                    if(!Installed(stage)||!PayloadIdentity(ReadLimitedFile(Script(stage),1024*1024),BridgeVersion,BridgeCode))
                        throw new InvalidDataException("Bundled bridge identity does not match setup.");
                    Directory.Move(stage,target);
                }
                InstallStableManager();
                EnsureManagerKey();
                if(select)SelectVersion(target);
            }finally{if(held)mutex.ReleaseMutex();}
        }
    }
    static bool PortOpen() {
        using(var c=new TcpClient()) {
            try{var ar=c.BeginConnect("127.0.0.1",8770,null,null);if(!ar.AsyncWaitHandle.WaitOne(1200))return false;c.EndConnect(ar);return true;}catch{return false;}
        }
    }
    // Never start over a different listener, and never stop a pre-existing bridge.
    static bool IsBridge() {
        try {
            var r=(HttpWebRequest)WebRequest.Create("http://127.0.0.1:8770/v1/status");r.Proxy=null;r.AllowAutoRedirect=false;r.Timeout=1500;r.ReadWriteTimeout=1500;
            using(var response=(HttpWebResponse)r.GetResponse()) return false;
        }catch(WebException e){
            var response=e.Response as HttpWebResponse;if(response==null)return false;
            using(response) {
                if(response.StatusCode!=HttpStatusCode.Unauthorized||!(response.Headers["Server"]??"").StartsWith("OpenReaderRemote/",StringComparison.Ordinal))return false;
                using(var sr=new StreamReader(response.GetResponseStream()))return sr.ReadToEnd().Contains("Invalid pairing key");
            }
        }
    }
    static string StartBridge() { string dir=ProgramDir,result=StartOwned(dir);if(Managed(dir))TryUnlock();return result; }
    static string StopBridge() {
        string dir=ProgramDir;
        if(!Managed(dir))return "No manager-owned running bridge was found. Other processes were left untouched.";
        int pid;long started;
        using(var p=OwnedBridge(dir)){if(p==null)return "Managed bridge stopped.";pid=p.Id;started=p.StartTime.ToUniversalTime().Ticks;}
        if(!TryMaintenance("lock"))return "Pause phone playback, wait until the connection closes, and try again.";
        bool stopped=false;
        try {
            if(!SameManaged(dir,pid,started))throw new InvalidOperationException("The listener changed; no process was stopped.");
            StopOwned(dir);stopped=true;return "Manager bridge stopped. Connection credentials preserved.";
        }finally { if(!stopped&&SameManaged(dir,pid,started))TryUnlock(); }
    }
    static string Startup(bool enable) {
        using(var key=Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run")) {
            const string name="OpenReaderRemoteBridge";
            string command=Quote(StableExe)+" --manager";
            string existing=key.GetValue(name) as string;
            if(enable){
                if(!Installed(ProgramDir)||!File.Exists(StableExe))throw new InvalidOperationException("Install the bridge first.");
                // Only replace an older OpenReader Remote wizard's own startup entry.
                if(!String.IsNullOrEmpty(existing)&&!String.Equals(existing,command,StringComparison.OrdinalIgnoreCase)){
                    string old=Quote(Path.Combine(InstallRoot,"bridge-2.18",ExeName))+" --start-bridge";
                    if(!String.Equals(existing,old,StringComparison.OrdinalIgnoreCase))return "A different startup entry exists; it was not changed.";
                }
                key.SetValue(name,command,RegistryValueKind.String);
                return "Manager will start the bridge at Windows sign-in. OpenReader itself must also be running.";
            }
            if(String.Equals(existing,command,StringComparison.OrdinalIgnoreCase))key.DeleteValue(name,false);
            else if(existing!=null)return "A different startup entry exists; it was not removed.";
            return "Manager startup disabled.";
        }
    }
    static string TailscaleDns(string tail) {
        var r=Run(tail,"status --json",Path.GetDirectoryName(tail),15);
        if(r.Code!=0)throw new InvalidOperationException("Sign in to Tailscale first. "+r.Err);
        var status=Parse(r.Out);string dns=TextValue(Get(Dict(Get(status,"Self")),"DNSName")).TrimEnd('.');
        if(TextValue(Get(status,"BackendState"))!="Running"||!Regex.IsMatch(dns,@"^[a-zA-Z0-9][a-zA-Z0-9.-]*\.ts\.net$"))throw new InvalidOperationException("Tailscale is not connected, or MagicDNS is unavailable. Sign in and enable MagicDNS.");
        return dns;
    }
    static Dictionary<string,object> ServeStatus(string tail) {
        var r=Run(tail,"serve status --json",Path.GetDirectoryName(tail),20);
        if(r.Code!=0)throw new InvalidOperationException("Cannot inspect Tailscale Serve; sign in and approve administrator access. "+r.Err);
        return Parse(r.Out);
    }
    // 0 = free 443, 1 = exact private bridge mapping, -1 = conflicting configuration.
    static int RouteState(Dictionary<string,object> c,string dns) {
        var funnel=Dict(Get(c,"AllowFunnel"));
        foreach(var x in funnel)if(IsTrue(x.Value))return -1;
        var tcp=Dict(Get(c,"TCP"));var web=Dict(Get(c,"Web"));
        string host=dns+":443";bool anyWeb443=false;
        foreach(var x in web)if(x.Key.EndsWith(":443",StringComparison.OrdinalIgnoreCase)){
            anyWeb443=true;
            if(!String.Equals(x.Key,host,StringComparison.OrdinalIgnoreCase))return -1;
        }
        if(!tcp.ContainsKey("443")&&!anyWeb443)return 0;
        var t=Dict(Get(tcp,"443"));
        var handlers=Dict(Get(Dict(Get(web,host)),"Handlers"));
        var route=Dict(Get(handlers,"/"));
        string proxy=TextValue(Get(route,"Proxy"));
        if(!IsTrue(Get(t,"HTTPS"))||handlers.Count!=1||route.Count!=1||!(proxy=="http://127.0.0.1:8770"||proxy=="http://localhost:8770"))return -1;
        return 1;
    }
    static void EnablePrivate() {
        if(!IsBridge())throw new InvalidOperationException("Start the OpenReader Remote bridge first.");
        string tail=TailPath(),dns=TailscaleDns(tail);
        int state=RouteState(ServeStatus(tail),dns);
        if(state<0)throw new InvalidOperationException("An existing Tailscale HTTPS or Funnel configuration conflicts. Nothing was changed. Review it manually in Tailscale; this wizard never replaces existing routes or enables Funnel.");
        if(state==0) {
            var result=Run(tail,"serve --bg 8770",Path.GetDirectoryName(tail),90);
            if(result.Code!=0)throw new InvalidOperationException("Tailscale could not enable private Serve. Follow its sign-in or HTTPS approval instructions, then retry:\n"+result.Out+"\n"+result.Err);
        }
        if(RouteState(ServeStatus(tail),dns)!=1)throw new InvalidOperationException("The expected private HTTPS route could not be verified. No phone address will be displayed.");
        using(var dialog=new Form{Text="Private connection ready",StartPosition=FormStartPosition.CenterScreen,Width=570,Height=205,FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false}){
            var label=new Label{Text="Connect your phone to the same Tailscale account. Enter this address in OpenReader Remote:",Left=18,Top=15,Width=515,Height=42};
            var address=new TextBox{Text="https://"+dns,Left=18,Top=68,Width=515,ReadOnly=true};
            var copy=new Button{Text="Copy address",Left=18,Top=107,Width=145,Height=33};
            copy.Click+=(s,e)=>Clipboard.SetText(address.Text);
            var done=new Button{Text="Done",Left=390,Top=107,Width=143,Height=33};done.Click+=(s,e)=>dialog.Close();
            dialog.Controls.AddRange(new Control[]{label,address,copy,done});dialog.ShowDialog();
        }
    }
    static void LaunchUrl(string url) { Process.Start(new ProcessStartInfo(url){UseShellExecute=true}); }
    sealed class Wizard:Form {
        readonly TextBox log=new TextBox{Multiline=true,ReadOnly=true,ScrollBars=ScrollBars.Vertical,BackColor=Color.White,Font=new Font("Segoe UI",10),Dock=DockStyle.Fill};
        readonly TextBox pairing=new TextBox{UseSystemPasswordChar=true,ReadOnly=true,Width=415};
        readonly Label status=new Label{AutoSize=true,Text="Ready. Start with step 1.",ForeColor=Color.FromArgb(22,108,93)};
        readonly List<Button> actions=new List<Button>();
        readonly NotifyIcon tray=new NotifyIcon{Icon=SystemIcons.Application,Text="OpenReader Remote",Visible=true};
        readonly System.Windows.Forms.Timer timer=new System.Windows.Forms.Timer{Interval=2000};
        readonly Label managerStatus=new Label{Dock=DockStyle.Fill,AutoEllipsis=true,ForeColor=Color.FromArgb(22,108,93)};
        bool busy,exiting,authorizationCheckPending; string lastRequest="";
        public Wizard(bool autostart){
            Text="OpenReader Remote - PC manager "+Version;ClientSize=new Size(780,785);MinimumSize=new Size(765,730);StartPosition=FormStartPosition.CenterScreen;Font=new Font("Segoe UI",10);BackColor=Color.FromArgb(245,248,249);
            var root=new TableLayoutPanel{Dock=DockStyle.Fill,Padding=new Padding(17),RowCount=10,ColumnCount=1,AutoScroll=true};
            root.RowStyles.Add(new RowStyle(SizeType.Absolute,62));for(int i=0;i<5;i++)root.RowStyles.Add(new RowStyle(SizeType.Absolute,67));
            root.RowStyles.Add(new RowStyle(SizeType.Absolute,40));root.RowStyles.Add(new RowStyle(SizeType.Absolute,76));root.RowStyles.Add(new RowStyle(SizeType.Absolute,36));root.RowStyles.Add(new RowStyle(SizeType.Percent,100));
            var title=new Label{Text="OpenReader Remote\nPC bridge manager - private Tailscale connection",Font=new Font("Segoe UI",16,FontStyle.Bold),AutoSize=true};
            root.Controls.Add(title,0,0);
            root.Controls.Add(Row("1  Install bridge files", "Includes Python. No system Python or admin install.", Make("Install / check",()=>{Install();Append("Bridge files installed. Existing credentials and playback were not changed.");Check();RequestAuthorizationCheck();}),ButtonUrl("OpenReader", "https://github.com/richardr1126/openreader/releases/latest"),ButtonUrl("Tailscale", "https://tailscale.com/download/windows")),0,1);
            root.Controls.Add(Row("2  Authorize OpenReader", "Open Desktop, select Kokoro, then approve in your browser.",Make("Authorize",()=>AuthorizeBridge(false))),0,2);
            root.Controls.Add(Row("3  Start the bridge", "Runs in the background. An older wizard bridge can be migrated safely.",Make("Start bridge",()=>StartOrMigrate()),Make("Stop managed bridge",()=>Append(StopBridge()))),0,3);
            root.Controls.Add(Row("4  Enable private connection", "Uses only Tailscale Serve. Administrator approval may appear.",Make("Private connection",()=>{if(!IsBridge())throw new InvalidOperationException("Start the bridge first.");var psi=new ProcessStartInfo(Assembly.GetExecutingAssembly().Location,"--private-serve"){UseShellExecute=true,Verb="runas"};using(var p=Process.Start(psi)){p.WaitForExit();if(p.ExitCode!=0)throw new InvalidOperationException("Private connection was not completed. Retry after the issue is resolved.");}Append("Private address verified in the setup dialog.");})),0,4);
            var copy=Make("Copy key",()=>{Require();var r=Bridge(ProgramDir,"pair",10);var match=Regex.Match(r.Out,@"Pairing key \(keep private\): ([A-Za-z0-9_-]{32,128})");if(r.Code!=0||!match.Success)throw new InvalidOperationException("Could not create or read the pairing key.");Ui(()=>{pairing.Text=match.Groups[1].Value;Clipboard.SetText(pairing.Text);status.Text="Pairing key copied. Keep it private.";});});
            var reveal=new Button{Text="Show / hide",Width=96,Height=30};reveal.Click+=(s,e)=>pairing.UseSystemPasswordChar=!pairing.UseSystemPasswordChar;
            var pairFlow=new FlowLayoutPanel{Dock=DockStyle.Fill,WrapContents=false};pairFlow.Controls.Add(pairing);pairFlow.Controls.Add(copy);pairFlow.Controls.Add(reveal);
            var pairGroup=new Panel{Dock=DockStyle.Fill};pairGroup.Controls.Add(pairFlow);var cap=new Label{Text="5  Copy pairing key into the Android app (never share publicly).",Dock=DockStyle.Top,Height=23};pairGroup.Controls.Add(cap);root.Controls.Add(pairGroup,0,5);
            var startRow=new FlowLayoutPanel{Dock=DockStyle.Fill,WrapContents=false};startRow.Controls.Add(Make("Start at sign-in",()=>Append(Startup(true))));startRow.Controls.Add(Make("Disable startup",()=>Append(Startup(false))));startRow.Controls.Add(status);root.Controls.Add(startRow,0,6);
            root.Controls.Add(Row("Bridge updates","Signed GitHub packages. Playback must be paused before the bridge can restart.",
                Make("Check for bridge update",()=>CheckUpdate()),
                Make("Install checked version",()=>LocalUpdate())),0,7);
            root.Controls.Add(managerStatus,0,8);root.Controls.Add(log,0,9);Controls.Add(root);
            var menu=new ContextMenuStrip();
            menu.Items.Add("Open manager",null,(a,b)=>RestoreWindow());
            menu.Items.Add("Start bridge",null,(a,b)=>RunAction(()=>StartOrMigrate()));
            menu.Items.Add("Stop managed bridge",null,(a,b)=>RunAction(()=>Append(StopBridge())));
            menu.Items.Add("Check for bridge update",null,(a,b)=>RunAction(()=>CheckUpdate()));
            menu.Items.Add("Install checked version",null,(a,b)=>RunAction(()=>LocalUpdate()));
            menu.Items.Add("Configure Desktop auto-reopen...",null,(a,b)=>ConfigureDesktopRecovery());
            menu.Items.Add("Disable Desktop auto-reopen",null,(a,b)=>RunAction(()=>{
                AtomicWrite(DesktopRecoveryFile(),EncodeJSON(new{enabled=false}));
                Append("Desktop auto-reopen disabled.");
            }));
            menu.Items.Add("Exit manager",null,(a,b)=>ExitManager());
            tray.ContextMenuStrip=menu;tray.DoubleClick+=(a,b)=>RestoreWindow();
            FormClosing+=(a,b)=>{if(!exiting&&b.CloseReason==CloseReason.UserClosing){b.Cancel=true;Hide();tray.ShowBalloonTip(2000,"OpenReader Remote","Manager remains active in the system tray.",ToolTipIcon.Info);}};
            FormClosed+=(a,b)=>{timer.Stop();tray.Visible=false;tray.Dispose();ExpireManagerStatus();};
            timer.Tick+=(a,b)=>TickManager();timer.Start();
            Shown+=(a,b)=>{
                if(autostart){Hide();RunAction(()=>{Require();EnsureManagerKey();Append(StartBridge());RequestAuthorizationCheck();});}
                else{authorizationCheckPending=true;TickManager();}
            };

        }
        static string DesktopRecoveryFile(){return Path.Combine(Local,"OpenReaderRemote","desktop-recovery.json");}
        void ConfigureDesktopRecovery(){
            if(busy)return;
            using(var dialog=new OpenFileDialog{Title="Choose the OpenReader Desktop executable to reopen on active phone demand",
                Filter="OpenReader Desktop executable|OpenReader Desktop.exe",CheckFileExists=true,Multiselect=false}){
                try{
                    var prior=ReadObject(DesktopRecoveryFile(),4096);
                    string old=TextValue(Get(prior,"executable"));
                    if(File.Exists(old))dialog.FileName=old;
                }catch{}
                if(dialog.ShowDialog()!=DialogResult.OK)return;
                string exe=Path.GetFullPath(dialog.FileName);
                if(!Regex.IsMatch(exe,@"^[A-Za-z]:\\")||!String.Equals(Path.GetFileName(exe),"OpenReader Desktop.exe",StringComparison.OrdinalIgnoreCase)){
                    MessageBox.Show("Select a local OpenReader Desktop.exe.","Desktop auto-reopen");return;
                }
                if(MessageBox.Show("Automatically reopen this Desktop executable when a paired phone actively needs rendering or playback? Passive status checks will not reopen it. You can disable this at any time from the tray.\n\n"+exe,
                    "Enable Desktop auto-reopen",MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes)return;
                RunAction(()=>{AtomicWrite(DesktopRecoveryFile(),EncodeJSON(new{enabled=true,executable=exe}));Append("Desktop auto-reopen enabled for active phone demand.");});
            }
        }
        void Ui(Action a){if(IsDisposed)return; if(InvokeRequired)BeginInvoke(a);else a();}
        void Append(string s){Ui(()=>{log.AppendText(s+Environment.NewLine);});}
        void Require(){if(!Installed(ProgramDir))throw new InvalidOperationException("Complete step 1 first.");}
        void StartOrMigrate(){
            Require();
            int pid;long started;
            if(!Managed(ProgramDir)&&TryLegacyIdentity(out pid,out started)){
                bool agreed=false;
                Invoke((Action)(()=>agreed=ShowLegacyMigrationPrompt()));
                if(!agreed){Append("Migration cancelled; the older bridge is still running.");return;}
                Append("Waiting for the previous bridge's phone playback checkpoint to become idle...");
                Append(MigrateLegacyBridge(pid,started));
            }else Append(StartBridge());
            RequestAuthorizationCheck();
        }
        bool ShowLegacyMigrationPrompt(){
            using(var dialog=new Form{Text="Migrate previous OpenReader Remote bridge",StartPosition=FormStartPosition.CenterScreen,ClientSize=new Size(570,244),Font=new Font("Segoe UI",10),FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,ShowInTaskbar=!Visible}){
                var text=new Label{Text="The older setup wizard's verified bridge is already running.\n\nPause playback on your phone before continuing. The manager will wait for saved playback activity to become idle, stop only that older bridge and start the new version. Your pairing key, Tailscale address, authorization and reading positions stay the same.",Left=18,Top=15,Width=534,Height=138};
                var confirm=new Button{Text="Migrate now (I paused)",Left=210,Top=186,Width=198,Height=38,DialogResult=DialogResult.Yes};
                var cancel=new Button{Text="Cancel",Left=426,Top=186,Width=126,Height=38,DialogResult=DialogResult.No};
                dialog.Controls.AddRange(new Control[]{text,confirm,cancel});dialog.AcceptButton=cancel;dialog.CancelButton=cancel;
                return (Visible?dialog.ShowDialog(this):dialog.ShowDialog())==DialogResult.Yes;
            }
        }
        void RequestAuthorizationCheck(){Ui(()=>authorizationCheckPending=true);}
        void AuthorizeBridge(bool alreadyAgreed){
            Require();
            if(!alreadyAgreed){
                var existing=Bridge(ProgramDir,"check",10);
                if(existing.Code==0&&IsTrue(Get(Parse(existing.Out),"paired"))){
                    bool renew=false;
                    Invoke((Action)(()=>renew=MessageBox.Show(this,"An existing authorization was found. Renew only to enable new permissions (such as per-book voices) or repair authorization. OpenReader will ask you to approve the replacement. Renew now?","Renew authorization",MessageBoxButtons.YesNo,MessageBoxIcon.Question)==DialogResult.Yes));
                    if(!renew){Append("Existing authorization was preserved.");return;}
                }
            }
            Append("Approve the connected app in OpenReader.");
            var r=Bridge(ProgramDir,"authorize",650,Append);
            if(r.Code!=0)throw new InvalidOperationException("Authorization did not complete. Retry after opening OpenReader.");
            Append("Authorization completed.");RequestAuthorizationCheck();
        }
        void CheckAuthorizationPopup(){
            var info=ReadAuthorization(ProgramDir);
            string promptFile=Path.Combine(ManagerRoot,"authorization-prompt.txt");
            if(info.Status=="ready"){
                if(File.Exists(promptFile))AtomicWrite(promptFile,"");
                return;
            }
            string prior=File.Exists(promptFile)?ReadLimitedFile(promptFile,4096).Trim():"";
            if(!ShouldOfferAuthorization(info,prior))return;
            // Remember the specific missing grant before presenting the popup. "Later"
            // leaves the existing grant completely untouched, including across relaunch.
            AtomicWrite(promptFile,AuthorizationSignature(info));
            bool agreed=false;
            Invoke((Action)(()=>agreed=ShowAuthorizationPrompt(info)));
            if(agreed)AuthorizeBridge(true);else Append("Authorization unchanged. Use Authorize when ready.");
        }
        bool ShowAuthorizationPrompt(AuthorizationState info){
            string body=info.Status=="missing"
                ?"OpenReader has not yet been authorized for this bridge."
                :"The bridge needs additional OpenReader permissions.";
            if(info.Missing.Contains("documents:write"))body+="\n\nVoice selection for individual books requires documents:write (change a book's voice setting).";
            body+="\n\nMissing permissions: "+String.Join(", ",info.Missing.ToArray())+".";
            if(info.PlaybackAuthorized)body+="\n\nExisting playback authorization can stay in use if you choose Later.";
            body+="\n\nAuthorize now opens OpenReader's approval page. You must still approve it yourself.";
            using(var dialog=new Form{Text="OpenReader authorization",StartPosition=FormStartPosition.CenterScreen,ClientSize=new Size(590,320),FormBorderStyle=FormBorderStyle.FixedDialog,MaximizeBox=false,MinimizeBox=false,Font=new Font("Segoe UI",10),ShowInTaskbar=!Visible}){
                var label=new Label{Text=body,Left=18,Top=15,Width=554,Height=245};
                var yes=new Button{Text="Authorize now",Left=290,Top=273,Width=135,Height=34,DialogResult=DialogResult.Yes};
                var later=new Button{Text="Later",Left=437,Top=273,Width=135,Height=34,DialogResult=DialogResult.No};
                dialog.Controls.AddRange(new Control[]{label,yes,later});dialog.AcceptButton=later;dialog.CancelButton=later;
                return (Visible?dialog.ShowDialog(this):dialog.ShowDialog())==DialogResult.Yes;
            }
        }
        void Check(){Require();try{var r=Bridge(ProgramDir,"check",12);if(r.Code==0)Append("OpenReader Desktop is reachable. Authorized: "+IsTrue(Get(Parse(r.Out),"paired"))+".");else Append("OpenReader not ready. Start Desktop and select a local Kokoro voice.");}catch{Append("OpenReader not ready. Start Desktop and retry.");}
            try{TailPath();Append("Tailscale is installed. Sign in before step 4.");}catch{Append("Tailscale missing. Use its download button.");}
        }
        Button ButtonUrl(string name,string url){var b=new Button{Text=name,AutoSize=true,Height=28};b.Click+=(s,e)=>{try{LaunchUrl(url);}catch{Append("Open this address manually: "+url);}};return b;}
        Panel Row(string name,string detail,params Control[] buttons){var p=new Panel{Dock=DockStyle.Fill};var flow=new FlowLayoutPanel{Dock=DockStyle.Bottom,Height=35,WrapContents=false};flow.Controls.AddRange(buttons);p.Controls.Add(flow);p.Controls.Add(new Label{Text=name+" â€” "+detail,Dock=DockStyle.Top,Height=28,AutoEllipsis=true});return p;}
        Button Make(string name,Action action){var b=new Button{Text=name,AutoSize=true,Height=30};actions.Add(b);b.Click+=(s,e)=>RunAction(action);return b;}
        void RestoreWindow(){Show();WindowState=FormWindowState.Normal;Activate();}
        void ExitManager(){
            RestoreWindow();
            if(busy){MessageBox.Show(this,"An operation is in progress. Wait for it to finish.","OpenReader Remote");return;}
            if(MessageBox.Show(this,"Exit the manager? The bridge will keep running, but phone-initiated bridge updates will be unavailable.","OpenReader Remote",MessageBoxButtons.YesNo,MessageBoxIcon.Question)!=DialogResult.Yes)return;
            exiting=true;Close();
        }
        void RunAction(Action action){
            if(busy)return;
            busy=true;foreach(var x in actions)x.Enabled=false;status.Text="Working...";
            Task.Run(()=>{try{action();Ui(()=>{if(status.Text=="Working...")status.Text="Step complete.";});}
            catch(Exception ex){Append("Error: "+ex.Message);Ui(()=>status.Text="Step needs attention.");}
            finally{Ui(()=>{busy=false;foreach(var x in actions)x.Enabled=true;TickManager();});}});
        }
        void CheckUpdate(){
            SetManagerState("checking",null,"Checking signed bridge release.");
            try{
                var release=FetchRelease();
                if(IsNewer(release,ProgramDir)){
                    SetManagerState("available",release.Version,"Bridge update "+release.Version+" available.");
                    Append("Verified signed bridge release "+release.Version+".");
                }else{SetManagerState("idle",null,"Bridge is up to date.");Append("Bridge is up to date.");}
            }catch{SetManagerState("error",null,"Could not verify the bridge release.");throw;}
        }
        void LocalUpdate(){
            string target=AvailableVersion;
            if(String.IsNullOrEmpty(target))throw new InvalidOperationException("Check for a newer signed bridge version first.");
            bool agreed=false;Invoke((Action)(()=>agreed=MessageBox.Show(this,"Install bridge "+target+" when phone playback is paused? OpenReader itself will stay running.","Bridge update",MessageBoxButtons.YesNo,MessageBoxIcon.Question)==DialogResult.Yes));
            if(agreed)DoUpdate(target);
        }
        void DoUpdate(string target){
            try{UpdateOwnedBridge(target);Append("Bridge "+target+" installed and verified.");RequestAuthorizationCheck();}
            catch{lock(StateLock){if(ManagerState!="error")SetManagerState("error",null,"Bridge update failed. Check the PC manager.");}throw;}
        }
        void TickManager(){
            try{
                if(Installed(ProgramDir))EnsureManagerKey();
                bool managed=PublishManagerStatus();
                managerStatus.Text="Bridge "+CurrentVersion(ProgramDir)+" | "+(managed?"Managed bridge running":PortOpen()?"Existing listener (not managed)":"Bridge stopped")+" | "+ManagerMessage;
                tray.Text=managed?"OpenReader Remote - bridge running":"OpenReader Remote - manager";
                if(busy)return;
                if(authorizationCheckPending&&Installed(ProgramDir)){
                    authorizationCheckPending=false;
                    RunAction(()=>CheckAuthorizationPopup());return;
                }
                if(!managed)return;
                var request=ReadRequest(ref lastRequest);
                if(request==null)return;
                if(request.Action=="check")RunAction(()=>CheckUpdate());
                else if(request.Action=="install")RunAction(()=>DoUpdate(request.Version));
            }catch{managerStatus.Text="Manager status unavailable. Check the installation.";}
        }
    }
    static int SelfTest() {
        string temp=Path.Combine(Path.GetTempPath(),"OpenReaderRemote-SetupTest-"+Guid.NewGuid().ToString("N"));
        string full=Path.GetFullPath(temp), parent=Path.GetFullPath(Path.GetTempPath()).TrimEnd(Path.DirectorySeparatorChar)+Path.DirectorySeparatorChar;
        if(!full.StartsWith(parent,StringComparison.OrdinalIgnoreCase)||!Path.GetFileName(full).StartsWith("OpenReaderRemote-SetupTest-"))return 2;
        try{
            Extract(full);if(!Installed(full)||!PayloadIdentity(ReadLimitedFile(Script(full),1024*1024),BridgeVersion,BridgeCode))return 3;
            var env=new Dictionary<string,string>{{"LOCALAPPDATA",Path.Combine(full,"isolated-local")},{"APPDATA",Path.Combine(full,"isolated-roaming")}};
            var test=Py(full,"-c "+Quote("import sys, pathlib, json; sys.path.insert(0,str(pathlib.Path.cwd())); import bridge, phone_stream, update_channel; assert bridge.BRIDGE_VERSION == pathlib.Path('installed.txt').read_text().strip(); assert bridge.BRIDGE_VERSION_CODE == int(pathlib.Path('version-code.txt').read_text()); k=bridge.key(); assert len(k)>=32; assert 'isolated-local' in str(bridge.STATE); assert bridge.key()==k; assert bridge.STATE.joinpath('pairing.json').exists(); import http.server, threading, urllib.request, urllib.error; s=http.server.ThreadingHTTPServer(('127.0.0.1',0),bridge.Handler); threading.Thread(target=s.serve_forever,daemon=True).start(); url='http://127.0.0.1:'+str(s.server_port)+'/v1/update'; r=urllib.request.Request(url,headers={'Authorization':'Bearer '+k}); assert urllib.request.urlopen(r,timeout=3).status==200; health=urllib.request.Request(url.replace('/v1/update','/v1/bridge/health'),headers={'Authorization':'Bearer '+k}); h=json.load(urllib.request.urlopen(health,timeout=3)); assert h['ok'] is True and h['version']==pathlib.Path('installed.txt').read_text().strip(); s.shutdown(); s.server_close()"),25,null,env);
            if(test.Code!=0)return 4;
            if(RouteState(Parse("{}"),"test.tail.ts.net")!=0)return 5;
            string good="{\"TCP\":{\"443\":{\"HTTPS\":true}},\"Web\":{\"test.tail.ts.net:443\":{\"Handlers\":{\"/\":{\"Proxy\":\"http://127.0.0.1:8770\"}}}}}";
            if(RouteState(Parse(good),"test.tail.ts.net")!=1)return 6;
            if(RouteState(Parse(good.Replace("8770","9999")),"test.tail.ts.net")!=-1)return 7;
            if(RouteState(Parse("{\"AllowFunnel\":{\"test.tail.ts.net:443\":true}}"),"test.tail.ts.net")!=-1)return 8;
            if(RouteState(Parse(good),"other.tail.ts.net")!=-1)return 9;
            if(RouteState(Parse("{\"TCP\":{\"443\":{\"HTTPS\":false}}}"),"test.tail.ts.net")!=-1)return 10;
            if(!ManagerSelfTest(full))return 12;
            return 0;
        }catch{return 11;}
        finally{try{if(Directory.Exists(full))Directory.Delete(full,true);}catch{}}
    }
    [STAThread] static int Main(string[] args){
        if(args.Length==1&&args[0]=="--self-test")return SelfTest();
                Application.EnableVisualStyles();Application.SetCompatibleTextRenderingDefault(false);
        if(args.Length==1&&args[0]=="--private-serve"){try{EnablePrivate();return 0;}catch(Exception e){MessageBox.Show(e.Message,"Tailscale setup",MessageBoxButtons.OK,MessageBoxIcon.Warning);return 1;}}
        bool autostart=args.Length==1&&(args[0]=="--manager"||args[0]=="--start-bridge");
        if(args.Length!=0&&!autostart)return 2;
        using(var gate=new Mutex(false,@"Local\OpenReaderRemoteManager")) {
            bool held=false;
            try{try{held=gate.WaitOne(0);}catch(AbandonedMutexException){held=true;}
                if(!held){if(!autostart)MessageBox.Show("The manager is already running. Open it from the system tray.","OpenReader Remote");return 0;}
                Application.Run(new Wizard(autostart));return 0;
            }finally{if(held)gate.ReleaseMutex();}
        }
    }
}
}
