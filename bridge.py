from __future__ import annotations
import argparse, subprocess, hashlib, hmac, http.server, json, math, os, re, secrets, socket, threading, time, urllib.error, urllib.parse, urllib.request, webbrowser
from pathlib import Path

# Explicit process-only test mode. Never fall back to the installed profile.
ISOLATED_TEST = os.environ.get("OPENREADER_REMOTE_ISOLATED_TEST") == "1"
STATE = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / ("OpenReaderRemoteSelectiveRefreshTest" if ISOLATED_TEST else "OpenReaderRemote")
PORT_FILE = Path(os.environ.get("APPDATA", "")) / ("OpenReaderSelectiveRefreshTest" if ISOLATED_TEST else "OpenReader") / "app-port"
BRIDGE_PORT = 8771 if ISOLATED_TEST else 8770
if ISOLATED_TEST:
    # Fail before any key, OAuth or manager state can be written through an
    # accidentally redirected test directory. Both directories must be distinct.
    for test,production in ((STATE,STATE.parent/"OpenReaderRemote"),(PORT_FILE.parent,PORT_FILE.parent.parent/"OpenReader")):
        t,p=test.resolve(),production.resolve()
        if t==p or p in t.parents or t in p.parents:raise RuntimeError("Isolated test directory overlaps production")
REFRESH_UPSTREAM_TIMEOUT = 150
BRIDGE_VERSION = "2.86"
BRIDGE_VERSION_CODE = 86
SCOPES = "reader:read reader:control documents:read documents:write audio:generate offline_access"
MAINTENANCE_LOCK = threading.RLock()
MAINTENANCE_UNTIL = 0.0
VERSION = re.compile(r"[0-9]{1,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?\Z")
ID = re.compile(r"[a-f0-9]{64}\Z")
LOCK = threading.RLock()
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}),NoRedirect())
class APIError(Exception):
    def __init__(self, status, data): self.status=status; self.data=data
def read_json(path, default=None):
    if not path.exists(): return default if default is not None else {}
    return json.loads(path.read_text(encoding="utf-8"))
def save_json(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp=path.with_name(path.name+"."+secrets.token_hex(8)+".tmp")
    try:
        tmp.write_text(json.dumps(data),encoding="utf-8")
        tmp.replace(path)
    finally:
        if tmp.exists():tmp.unlink()
def key():
    with LOCK:
        p=STATE/"pairing.json"
        if not p.exists(): save_json(p,{"key":secrets.token_urlsafe(32)})
        return read_json(p)["key"]
def bridge_identity():
    with LOCK:
        p=STATE/"bridge_identity.json"
        if not p.exists():save_json(p,{"id":secrets.token_hex(32)})
        value=read_json(p).get("id","")
        if not isinstance(value,str) or not ID.fullmatch(value):raise APIError(503,{"error":"PC bridge identity unavailable"})
        return value

def http_json(url, *, form=None, obj=None, bearer=None, timeout=70, method=None):
    h={"Accept":"application/json"}; data=None
    if form is not None: data=urllib.parse.urlencode(form).encode(); h["Content-Type"]="application/x-www-form-urlencoded"
    if obj is not None: data=json.dumps(obj).encode(); h["Content-Type"]="application/json"
    if bearer: h["Authorization"]="Bearer "+bearer
    req=urllib.request.Request(url,data=data,headers=h,method=method)
    try:
        with OPENER.open(req,timeout=timeout) as r:
            raw=r.read(8_000_001)
            if len(raw)>8_000_000: raise APIError(502,{"error":"Upstream response too large"})
            return json.loads(raw)
    except urllib.error.HTTPError as e:
        try: d=json.loads(e.read(100_000))
        except Exception: d={"error":"OpenReader returned HTTP "+str(e.code)}
        raise APIError(e.code,d) from None
    except (OSError,ValueError) as e:
        if timeout==REFRESH_UPSTREAM_TIMEOUT and (isinstance(e,TimeoutError) or isinstance(getattr(e,"reason",None),TimeoutError)):
            raise APIError(504,{"error":{"code":"PRONUNCIATION_REFRESH_TIMEOUT","message":"Pronunciation correction took too long. Retry this sentence; existing audio was kept."}}) from None
        raise APIError(503,{"error":"OpenReader is unavailable. Open Desktop and try again."}) from None
def discover_desktop():
    try: port=int(PORT_FILE.read_text().strip())
    except (OSError, ValueError): raise APIError(503,{"error":"Start OpenReader Desktop first."})
    if not 1<=port<=65535: raise APIError(503,{"error":"OpenReader port is invalid."})
    if ISOLATED_TEST:
        production=Path(os.environ.get("APPDATA",""))/"OpenReader"/"app-port"
        production_state=Path(os.environ.get("LOCALAPPDATA",str(Path.home())))/"OpenReaderRemote"
        if STATE.resolve()==production_state.resolve() or PORT_FILE.resolve()==production.resolve():
            raise APIError(503,{"error":"Test profile overlaps the installed OpenReader."})
        try: live_port=int(production.read_text().strip())
        except (OSError,ValueError): live_port=None
        if port==live_port:raise APIError(503,{"error":"Test OpenReader port overlaps the installed profile."})
    base=f"http://127.0.0.1:{port}"
    meta=http_json(base+"/.well-known/oauth-authorization-server/api/auth",timeout=5)
    resource=base+"/api/v1"
    for name in ("registration_endpoint","device_authorization_endpoint","token_endpoint"):
        if not str(meta.get(name,"")).startswith(base+"/api/auth/"):
            raise APIError(503,{"error":"Unexpected OpenReader OAuth endpoint."})
    return base,resource,meta
# Recovery is a local, opt-in manager setting. The paired phone can signal
# demand, but can never provide a path or arguments. No passive poll wakes it.
DESKTOP_RECOVERY = threading.local()
DESKTOP_RECOVERY_LOCK = threading.Lock()
DESKTOP_RECOVERY_ATTEMPTS = []
DESKTOP_RECOVERY_PATHS = frozenset((
    "/v1/phone/download-plan", "/v1/phone/download-start", "/v1/phone/start",
    "/v1/phone/background-start", "/v1/phone/background-ready",
    "/v1/phone/refresh-preview", "/v1/phone/refresh-segment",
    "/v1/phone/desktop-demand",
))
def desktop_recovery_config():
    if ISOLATED_TEST or os.name != "nt":return None
    try:
        path=STATE/"desktop-recovery.json"
        if path.stat().st_size>4096:return None
        data=read_json(path)
        raw=data.get("executable")
        if data.get("enabled") is not True or not isinstance(raw,str):return None
        if not re.fullmatch(r"[A-Za-z]:[\\/].+",raw) or raw.startswith("\\\\"):return None
        exe=Path(raw).resolve(strict=True)
        if not exe.is_file() or exe.name.casefold()!="openreader desktop.exe" or not re.fullmatch(r"[A-Za-z]:[\\/].+",str(exe)):return None
        return exe
    except (OSError,ValueError,TypeError,AttributeError):return None

def desktop_process_running():
    # Toolhelp is read-only and available to a non-admin Windows process.
    # Return unknown on any enumeration failure, never assume absence.
    if os.name!="nt":return None
    import ctypes
    from ctypes import wintypes
    class ProcessEntry(ctypes.Structure):
        _fields_=[("dwSize",wintypes.DWORD),("cntUsage",wintypes.DWORD),
                  ("th32ProcessID",wintypes.DWORD),("th32DefaultHeapID",ctypes.c_size_t),
                  ("th32ModuleID",wintypes.DWORD),("cntThreads",wintypes.DWORD),
                  ("th32ParentProcessID",wintypes.DWORD),("pcPriClassBase",wintypes.LONG),
                  ("dwFlags",wintypes.DWORD),("szExeFile",wintypes.WCHAR*260)]
    try:
        kernel=ctypes.WinDLL("kernel32",use_last_error=True)
        create=kernel.CreateToolhelp32Snapshot
        create.argtypes=[wintypes.DWORD,wintypes.DWORD];create.restype=wintypes.HANDLE
        first=kernel.Process32FirstW;next_=kernel.Process32NextW
        for fn in (first,next_):
            fn.argtypes=[wintypes.HANDLE,ctypes.POINTER(ProcessEntry)];fn.restype=wintypes.BOOL
        close=kernel.CloseHandle;close.argtypes=[wintypes.HANDLE];close.restype=wintypes.BOOL
        handle=create(2,0)
        if not handle or handle==ctypes.c_void_p(-1).value:return None
        try:
            row=ProcessEntry();row.dwSize=ctypes.sizeof(row)
            if not first(handle,ctypes.byref(row)):return None
            while True:
                if row.szExeFile.casefold()=="openreader desktop.exe":return True
                if not next_(handle,ctypes.byref(row)):
                    return False if ctypes.get_last_error()==18 else None
        finally:close(handle)
    except (OSError,ValueError,AttributeError):return None

def desktop_port_busy():
    # Never launch a competing service into a profile with a live listener.
    try:port=int(PORT_FILE.read_text().strip())
    except FileNotFoundError:return False
    except (OSError,ValueError):return True
    if not 1<=port<=65535:return True
    try:
        with socket.create_connection(("127.0.0.1",port),timeout=.5):return True
    except ConnectionRefusedError:return False
    except OSError:return True

def request_desktop_recovery():
    if not getattr(DESKTOP_RECOVERY,"demand",False) or ISOLATED_TEST:return False
    exe=desktop_recovery_config()
    if exe is None:return False
    if not DESKTOP_RECOVERY_LOCK.acquire(blocking=False):return False
    try:
        ensure_not_maintaining()
        now=time.monotonic()
        DESKTOP_RECOVERY_ATTEMPTS[:]=[t for t in DESKTOP_RECOVERY_ATTEMPTS if now-t<1800]
        if len(DESKTOP_RECOVERY_ATTEMPTS)>=3 or (DESKTOP_RECOVERY_ATTEMPTS and now-DESKTOP_RECOVERY_ATTEMPTS[-1]<120):return False
        if desktop_port_busy() or desktop_process_running() is not False:return False
        # The local configuration is rechecked immediately before launch.
        if desktop_recovery_config()!=exe:return False
        ensure_not_maintaining()
        DESKTOP_RECOVERY_ATTEMPTS.append(now)
        try:
            subprocess.Popen([str(exe),"--user-data-dir="+str(PORT_FILE.parent)],cwd=str(exe.parent),
                             stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,
                             creationflags=getattr(subprocess,"CREATE_NEW_PROCESS_GROUP",0))
        except OSError:return False
        return True
    finally:DESKTOP_RECOVERY_LOCK.release()

def discover():
    try:return discover_desktop()
    except APIError as error:
        # Do not retry/replay any upstream mutation. The phone's existing
        # 503 retry resumes from its durable checkpoint after startup.
        if error.status==503 and request_desktop_recovery():
            raise APIError(503,{"error":"OpenReader Desktop is starting. Retry shortly."}) from None
        raise

def authorize():
    base,resource,meta=discover()
    client=http_json(meta["registration_endpoint"],obj={"client_name":"OpenReader Remote","application_type":"native","redirect_uris":[f"http://127.0.0.1:{BRIDGE_PORT}/callback"],"token_endpoint_auth_method":"none","grant_types":["authorization_code","refresh_token","urn:ietf:params:oauth:grant-type:device_code"],"response_types":["code"],"scope":SCOPES,"resources":[resource]})
    cid=client["client_id"]
    d=http_json(meta["device_authorization_endpoint"],form={"client_id":cid,"scope":SCOPES,"resource":resource})
    verify=d.get("verification_uri_complete") or d["verification_uri"]
    if not verify.startswith(base+"/"): raise RuntimeError("Unexpected device verification URL")
    print("Approve the app in OpenReader. Code:",d["user_code"],flush=True)
    print("If the window does not open, visit:",verify,flush=True)
    webbrowser.open(verify)
    until=time.monotonic()+d.get("expires_in",600); interval=max(5,d.get("interval",5))
    while time.monotonic()<until:
        time.sleep(interval)
        try:
            token=http_json(meta["token_endpoint"],form={"grant_type":"urn:ietf:params:oauth:grant-type:device_code","client_id":cid,"device_code":d["device_code"],"resource":resource})
            store_token(base,cid,token,requested_scope=SCOPES)
            print("Authorized. You can close this window.",flush=True)
            return
        except APIError as e:
            err=e.data.get("error") if isinstance(e.data,dict) else None
            if isinstance(err,dict): err=err.get("code") or err.get("error")
            if err=="authorization_pending": continue
            if err=="slow_down" or e.status==429: interval+=5; continue
            if e.status in (502,503,504): continue
            print("Device flow ended: HTTP",e.status,"error code",err,"response keys",list(e.data) if isinstance(e.data,dict) else [],flush=True)
            raise RuntimeError("Authorization ended. Run setup again.") from None
    raise RuntimeError("Authorization expired. Run setup again.")
def store_token(base,cid,token,old=None,requested_scope=None):
    data={"base":base,"client_id":cid,"access_token":token["access_token"],"expires_at":time.time()+token.get("expires_in",3600),"refresh_token":token.get("refresh_token") or (old or {}).get("refresh_token")}
    # An omitted scope in an initial OAuth response means the requested scope.
    # On a refresh, preserve the original grant; never silently expand it.
    data["scope"]=token.get("scope") or (old or {}).get("scope") or requested_scope or ""
    save_json(STATE/"oauth.json",data)
    return data
def token_for(base,resource,meta,force=False):
    with LOCK:
        d=read_json(STATE/"oauth.json")
        if d.get("base")!=base or not d.get("access_token"):
            raise APIError(401,{"error":"Pair OpenReader on your PC using Setup OpenReader Remote."})
        if not force and d.get("expires_at",0)>time.time()+60: return d["access_token"]
        if not d.get("refresh_token"): raise APIError(401,{"error":"OpenReader authorization expired. Run setup again."})
        try:
            t=http_json(meta["token_endpoint"],form={"grant_type":"refresh_token","client_id":d["client_id"],"refresh_token":d["refresh_token"],"resource":resource})
        except APIError as e:
            raise APIError(401,{"error":"OpenReader authorization must be renewed on the PC."}) from None
        # A separate authorization process may have just installed a new grant.
        # Do not overwrite that grant with a refresh of the old OAuth client.
        latest=read_json(STATE/"oauth.json")
        if latest.get("client_id")!=d.get("client_id") and latest.get("base")==base and latest.get("access_token"):
            return latest["access_token"]
        return store_token(base,d["client_id"],t,d)["access_token"]
def api(path,obj=None,method=None):
    base,resource,meta=discover()
    t=token_for(base,resource,meta)
    if re.fullmatch(r"/documents/[a-f0-9]{64}/playback/pronunciation-refresh",path):
        return http_json(resource+path,obj=obj,bearer=t,method=method,timeout=REFRESH_UPSTREAM_TIMEOUT)
    return http_json(resource+path,obj=obj,bearer=t,method=method)
def doc_id(value):
    if not isinstance(value,str) or not ID.fullmatch(value): raise APIError(400,{"error":"Invalid document ID"})
    return value
def skip_sentence(ident, direction):
    # Prepare the canonical plan locally; never return its text to the phone.
    current=api("/reader")
    if current.get("source")!="live" or (current.get("document") or {}).get("id")!=ident:
        return {"outcome":"not_open"}
    plan=api("/documents/"+ident+"/playback/prepare",{})
    if plan.get("status")!="ready": return {"outcome":"preparing"}
    keys={row["ordinal"]:row.get("segmentKey") for row in plan.get("segments",[]) if type(row.get("ordinal")) is int}
    current=api("/reader")
    if current.get("source")!="live" or (current.get("document") or {}).get("id")!=ident:
        return {"outcome":"not_open"}
    ordinal=current.get("segmentOrdinal")
    if type(ordinal) is not int or not current.get("segmentKey") or keys.get(ordinal)!=current["segmentKey"]:
        return {"outcome":"not_found"}
    target=keys.get(ordinal+direction)
    if not target: return {"outcome":"boundary"}
    return {"outcome":api("/reader/commands",{"type":"goto","documentId":ident,"at":target}).get("outcome")}

import sys
sys.path.insert(0,str(Path(__file__).resolve().parent))
from phone_stream import PhoneStream, BackgroundBook, PronunciationRefresh, SID
from update_channel import latest as latest_update, payload as update_payload, UpdateError
PHONE=PhoneStream(api,APIError,doc_id,OPENER,read_json,save_json,STATE)

_refresh_owner_cache=None
def refresh_owner():
    global _refresh_owner_cache
    d=read_json(STATE/"oauth.json")
    if not isinstance(d.get("client_id"),str) or not d.get("client_id"):raise APIError(401,{"error":"OpenReader authorization is required"})
    grant=(d.get("base"),d["client_id"])
    with LOCK:
        if _refresh_owner_cache and _refresh_owner_cache[0]==grant:return _refresh_owner_cache[1]
    result=api("/me");ident=result.get("id") if isinstance(result,dict) else None
    if not isinstance(ident,str) or not ident or len(ident)>512:raise APIError(401,{"error":"OpenReader identity is unavailable"})
    owner=hashlib.sha256((bridge_identity()+"\n"+ident).encode("utf-8")).hexdigest()
    with LOCK:
        current=read_json(STATE/"oauth.json")
        if (current.get("base"),current.get("client_id"))!=grant:raise APIError(409,{"error":"OpenReader authorization changed."})
        _refresh_owner_cache=(grant,owner)
    return owner

REFRESH=PronunciationRefresh(PHONE,api,APIError,STATE,refresh_owner,MAINTENANCE_LOCK,lambda:ensure_not_maintaining())
PHONE.refresh_cache=REFRESH

def background_read_session(ident,plan,scope):
    # A real phone player owns the live session. Never re-prepare it;
    # if none exists, prepare an inactive reader identity for this book.
    with MAINTENANCE_LOCK:
        ensure_not_maintaining()
        with PHONE.lock:
            current=PHONE.session
            if current and current["doc"]==ident:
                if current.get("scope")!=scope or current.get("download"):
                    raise APIError(423,{"error":"Wait for the other playback or download session to finish."})
                return current["sid"]
        live=api("/reader")
        if live.get("source")=="live" and (live.get("document") or {}).get("id")==ident and live.get("playback") in ("playing","preparing"):
            raise APIError(423,{"error":"Start the phone player first; the desktop is using this book."})
        result=api(f"/documents/{ident}/playback/sessions",{"planId":plan["planId"],"planSignature":plan["planSignature"],"ordinal":0})
        sid=result.get("sessionId","")
        if not isinstance(sid,str) or not SID.fullmatch(sid):raise APIError(502,{"error":"Invalid reader session"})
        return sid

def background_export_stream(ident,url):
    base,resource,meta=discover()
    u=urllib.parse.urlsplit(urllib.parse.urljoin(base+"/",url))
    expected=urllib.parse.urlsplit(base)
    if (u.scheme,u.hostname,u.port)!=(expected.scheme,expected.hostname,expected.port) or u.username or u.password or u.fragment or u.query or not re.fullmatch(r"/api/v1/documents/"+re.escape(ident)+r"/audiobooks/files/[a-f0-9]{64}",u.path):
        raise APIError(502,{"error":"Unexpected local audiobook download URL"})
    request=urllib.request.Request(u.geturl(),headers={"Authorization":"Bearer "+token_for(base,resource,meta),"Accept":"audio/mpeg"})
    try:
        response=OPENER.open(request,timeout=60)
        if response.status!=200 or response.headers.get("Content-Type","").split(";")[0]!="audio/mpeg":
            response.close();raise APIError(502,{"error":"Unexpected local audiobook format"})
        return response
    except (OSError,ValueError) as e:raise APIError(503,{"error":"Could not read the local audiobook."}) from None

BACKGROUND=BackgroundBook(PHONE,api,APIError,background_read_session,background_export_stream,
    gate=MAINTENANCE_LOCK,ensure_available=lambda:ensure_not_maintaining())

def manager_dir():
    return STATE/"bridge-manager"

def open_manager_text(path):
    # The Windows tray manager publishes by File.Replace. A normal Python
    # text handle denies FILE_SHARE_DELETE, blocking that replacement or
    # racing its transient removal. Open this small local IPC file directly
    # and allow the same sharing as the manager's own reader. Never change
    # the general credential/cache file policy.
    if os.name!="nt":return path.open("r",encoding="utf-8")
    import ctypes, msvcrt
    from ctypes import wintypes
    kernel=ctypes.WinDLL("kernel32",use_last_error=True)
    create=kernel.CreateFileW
    create.argtypes=[wintypes.LPCWSTR,wintypes.DWORD,wintypes.DWORD,wintypes.LPVOID,wintypes.DWORD,wintypes.DWORD,wintypes.HANDLE]
    create.restype=wintypes.HANDLE
    close=kernel.CloseHandle
    close.argtypes=[wintypes.HANDLE]
    close.restype=wintypes.BOOL
    handle=create(str(path),0x80000000,7,None,3,0x80,None) # GENERIC_READ, share read/write/delete, OPEN_EXISTING
    if handle==wintypes.HANDLE(-1).value:raise ctypes.WinError(ctypes.get_last_error())
    try:fd=msvcrt.open_osfhandle(handle,os.O_RDONLY|os.O_BINARY)
    except BaseException:
        close(handle)
        raise
    try:return os.fdopen(fd,"r",encoding="utf-8")
    except BaseException:
        os.close(fd)
        raise

def read_manager_text_once(path):
    with open_manager_text(path) as f:value=f.read(65537)
    if len(value)>65536:raise ValueError("Manager record too large")
    return value

def read_manager_record(path, decode, default=None, *, retry_missing=True, short_missing=False):
    # Bound retries (300 ms total sleep) to local file-read races. A missing
    # file on every attempt is distinct from an unreadable/malformed record.
    # No last-good status cache: stale data must never authorize a request.
    error=None
    for attempt,delay in enumerate((0,0.02,0.04,0.08,0.16)):
        if delay:time.sleep(delay)
        try:return decode(read_manager_text_once(path))
        except FileNotFoundError:
            if error is None and (not retry_missing or short_missing and attempt>=1):return default
        except (OSError,ValueError) as e:error=e
    if error is not None:raise error
    return default

def read_manager_json(path, *, retry_missing=True, short_missing=False):
    def decode(text):
        value=json.loads(text)
        if not isinstance(value,dict):raise ValueError("Invalid manager record")
        return value
    return read_manager_record(path,decode,retry_missing=retry_missing,short_missing=short_missing)

def valid_manager_timestamp(value):
    # JSON's Python decoder accepts non-standard NaN/Infinity tokens. Treat
    # these (and integers too large for a finite float) as unknown, not stale.
    if type(value) not in (int,float):return False
    try:return math.isfinite(value)
    except OverflowError:return False

def manager_pending():
    try:
        existing=read_manager_json(manager_dir()/"request.json")
        if existing is None or existing=={}:return False
        if not isinstance(existing.get("id"),str) or not re.fullmatch(r"[a-f0-9]{32}",existing["id"]) or not valid_manager_timestamp(existing.get("created")):raise ValueError("Invalid request")
        if not -5<=time.time()-existing["created"]<=300:return False
        handled=read_manager_record(manager_dir()/"last-request.txt",str.strip,"")
        return existing["id"]!=handled
    except (OSError,ValueError):return None

def manager_status():
    # Only small, fixed, non-private values from the local manager are exposed.
    # Read pending before status: the manager publishes checking before
    # consuming the request ID, so a consumed terminal result is fresh.
    pending=manager_pending()
    known=True
    try:
        raw=read_manager_json(manager_dir()/"status.json")
        if raw is None:raw={}
        elif (type(raw.get("managed")) is not bool or not isinstance(raw.get("version"),str)
              or not valid_manager_timestamp(raw.get("updated"))
              or raw.get("state") not in ("idle","checking","available","waiting","installing","complete","error")):
            raise ValueError("Invalid manager status")
        stamp=raw.get("updated")
        online=type(stamp) in (int,float) and -5<=time.time()-stamp<=15
        managed=raw.get("managed") is True and raw.get("version")==BRIDGE_VERSION
        state=raw["state"] if managed and online else "idle"
        available=raw.get("availableVersion")
        if not managed or not online or not isinstance(available,str) or not VERSION.fullmatch(available):available=None
        summary=raw.get("message") if managed and online else None
    except (OSError,ValueError,TypeError,AttributeError):
        known=False;online=managed=False;state="idle";available=None;summary=None
    messages={
        "idle":"PC bridge is ready.",
        "checking":"The PC is checking GitHub Releases.",
        "available":"A verified bridge update is available.",
        "waiting":"Pause phone playback and background downloads, then wait for the connection to become idle.",
        "installing":"The PC is installing and verifying the bridge update.",
        "complete":"The bridge update completed.",
        "error":"Bridge update failed or rolled back. Check the Windows manager."
    }
    message=messages[state] if managed else "Open the new Windows bridge manager on the PC. It must own the running bridge."
    if managed and not online:message="The PC bridge manager is not running. Reopen it from Windows."
    elif summary in ("Bridge is up to date.","Update failed; previous bridge restored.","Update failed; automatic rollback needs PC attention.","Could not verify the bridge release.","Bridge update failed. Check the PC manager."):message=summary
    if not known:message="PC manager status is temporarily unavailable. Try again shortly."
    return {"managed":managed,"version":BRIDGE_VERSION,"managerOnline":online,"state":state,"availableVersion":available,"message":message,"requestPending":pending,"statusKnown":known}

def manager_request(body):
    if not isinstance(body,dict) or body.get("action") not in ("check","install"):
        raise APIError(400,{"error":"Invalid bridge update request"})
    action=body["action"]
    if set(body)-{"action","version"} or (action=="check" and body.get("version") is not None):
        raise APIError(400,{"error":"Invalid bridge update request"})
    with LOCK:
        status=manager_status()
        if not status["statusKnown"]:raise APIError(409,{"error":"PC manager status is temporarily unavailable. Refresh before requesting an update."})
        if not status["managed"] or not status["managerOnline"]:raise APIError(409,{"error":"Install and run the Windows bridge manager first."})
        if status["state"] in ("checking","waiting","installing"):
            raise APIError(409,{"error":"A bridge update is already in progress."})
        target=body.get("version")
        if action=="install":
            if status["state"]!="available" or target!=status["availableVersion"] or not isinstance(target,str) or not VERSION.fullmatch(target):
                raise APIError(409,{"error":"Check for updates again before installing."})
            if tuple(map(int,target.split(".")))<=tuple(map(int,BRIDGE_VERSION.split("."))):
                raise APIError(400,{"error":"Bridge downgrade is not allowed."})
        # Re-read pending after the status snapshot. An unreadable request
        # or handled-ID record must never let a second mutation overwrite it.
        if status["requestPending"] is not False or manager_pending() is not False:
            raise APIError(409,{"error":"A bridge update request is waiting for the PC manager or could not be verified."})
        try:save_json(manager_dir()/"request.json",{"id":secrets.token_hex(16),"action":action,"version":target,"created":time.time()})
        except OSError:raise APIError(503,{"error":"PC manager request could not be confirmed. Refresh status before trying again."}) from None
        status["state"]="checking" if action=="check" else "waiting"
        status["message"]="Bridge update request sent to the PC."
        status["requestPending"]=True
        return status

def phone_busy(ident=None):
    with PHONE.lock:
        session=PHONE.session
        return bool(getattr(PHONE,"closing",0) or (session and (ident is None or session.get("doc")==ident)))

def maintenance(body):
    global MAINTENANCE_UNTIL
    if not isinstance(body,dict) or set(body)!={"managerKey","action"} or body.get("action") not in ("lock","unlock"):
        raise APIError(400,{"error":"Invalid maintenance request"})
    try:local=(read_manager_json(manager_dir()/"manager.json",retry_missing=False) or {}).get("key")
    except (OSError,ValueError,AttributeError):local=None
    supplied=body.get("managerKey")
    if not isinstance(local,str) or not isinstance(supplied,str) or not re.fullmatch(r"[A-Za-z0-9_-]{32,128}",local) or not hmac.compare_digest(local,supplied):
        raise APIError(403,{"error":"Only the local Windows manager may lock the bridge."})
    with MAINTENANCE_LOCK:
        if body["action"]=="unlock":
            save_json(manager_dir()/"maintenance.json",{"until":0})
            MAINTENANCE_UNTIL=0
            return {"locked":False}
        if phone_busy():raise APIError(409,{"error":{"code":"PHONE_SESSION_ACTIVE","message":"Phone playback is active. Pause and wait for the connection to close."}})
        if BACKGROUND.busy():raise APIError(409,{"error":{"code":"BACKGROUND_TRANSFER_ACTIVE","message":"A background book download is active. Pause it and wait for the transfer to become idle."}})
        if REFRESH.busy():raise APIError(409,{"error":{"code":"PRONUNCIATION_REFRESH_ACTIVE","message":"Wait for the current pronunciation correction to finish."}})
        # Keep the maintenance gate across the actual bridge process restart.
        # It expires if the manager crashes before it can unlock the new process.
        save_json(manager_dir()/"maintenance.json",{"until":time.time()+60})
        MAINTENANCE_UNTIL=time.monotonic()+60
        return {"locked":True}

def ensure_not_maintaining():
    try:
        path=manager_dir()/"maintenance.json"
        record=read_manager_json(path,retry_missing=False)
        if record is None:
            # A managed bridge can start while its persisted maintenance gate
            # is being atomically replaced. Retry a missing record whenever
            # the manager's directory is present. A genuinely absent record
            # only adds one 20 ms re-probe, not the longer error retry budget;
            # a standalone bridge without a manager directory need not wait.
            try:manager_dir().stat()
            except FileNotFoundError:pass
            else:record=read_manager_json(path,short_missing=True)
        until=0 if record is None else record.get("until")
        if not valid_manager_timestamp(until):raise ValueError("Invalid maintenance record")
    except (OSError,ValueError,TypeError,AttributeError):
        raise APIError(503,{"error":"PC bridge maintenance status is temporarily unavailable. Try again shortly."}) from None
    pending=type(until) in (int,float) and 0<until-time.time()<=65
    if pending or time.monotonic()<MAINTENANCE_UNTIL:
        raise APIError(503,{"error":"PC bridge maintenance is underway. Try again shortly."})

def authorization_status():
    """Report only the stored grant's scope/availability, never token or account data.

    Do not refresh or call the upstream account just to display a warning.
    A legacy grant from before scope metadata was stored supported regular
    playback but did not grant document-write permission.
    """
    required=SCOPES.split()
    playback={"reader:read","reader:control","documents:read","audio:generate","offline_access"}
    try:
        grant=read_json(STATE/"oauth.json")
        if not isinstance(grant,dict):
            raise ValueError("Invalid grant")
        usable=bool(grant.get("access_token") and (grant.get("refresh_token") or grant.get("expires_at",0)>time.time()))
        if not usable:
            return {"status":"missing","missingScopes":required,"playbackAuthorized":False,"message":"Authorize OpenReader in the Windows manager first."}
        saved=grant.get("scope")
        scopes=set(saved.split()) if isinstance(saved,str) and saved.strip() else playback
        missing=[s for s in required if s not in scopes]
        if not missing:
            return {"status":"ready","missingScopes":[],"playbackAuthorized":True,"message":"The stored OpenReader authorization covers the required permissions."}
        ok=playback.issubset(scopes)
        return {"status":"upgrade_required","missingScopes":missing,"playbackAuthorized":ok,
                "message":"OpenReader needs renewed authorization for missing permissions. Approve using the Windows manager."}
    except (OSError,ValueError,TypeError):
        return {"status":"unknown","missingScopes":[],"playbackAuthorized":False,"message":"Could not check the stored OpenReader authorization."}

def scope_allows_write():
    try:scope=read_json(STATE/"oauth.json").get("scope","")
    except (ValueError,OSError,AttributeError):return False
    return isinstance(scope,str) and "documents:write" in scope.split()

def voice_details(ident):
    voice=api("/documents/"+ident+"/playback/voice")
    provider,model=voice.get("provider"),voice.get("model")
    if provider!="kokoro" or not isinstance(model,str) or not model or len(model)>512:
        raise APIError(403,{"error":"Select local Kokoro in OpenReader. Other providers are not enabled for phone playback."})
    catalog=api("/voices?"+urllib.parse.urlencode({"provider":provider,"model":model}))
    if catalog.get("provider")!=provider or catalog.get("model")!=model or catalog.get("status") not in ("listed","defaults"):
        raise APIError(503,{"error":"Local voice catalogue is unavailable. Try again shortly."})
    voices=[]
    for row in catalog.get("data",[])[:500]:
        if not isinstance(row,dict):continue
        value,label=row.get("id"),row.get("name")
        if isinstance(value,str) and 0<len(value)<=512 and isinstance(label,str) and 0<len(label)<=200:
            voices.append({"id":value,"name":label})
    allowed=scope_allows_write()
    return {"provider":provider,"model":model,"voice":voice.get("voice"),"voiceName":voice.get("voiceName"),
            "editable":bool(voice.get("editable")) and allowed,"needsAuthorization":not allowed,
            "voices":voices,"override":voice.get("override")}

def change_voice(ident,body):
    if not isinstance(body,dict) or set(body)!={"voice","expectedOverride"}:
        raise APIError(400,{"error":"Invalid voice selection"})
    chosen=body.get("voice")
    if not isinstance(chosen,str) or not 0<len(chosen)<=512:
        raise APIError(400,{"error":"Invalid voice selection"})
    with MAINTENANCE_LOCK:
        ensure_not_maintaining()
        if phone_busy(ident):
            raise APIError(409,{"error":{"code":"PHONE_SESSION_ACTIVE","message":"Phone playback session active. Stop it before changing voice."}})
        if BACKGROUND.busy(ident):
            raise APIError(409,{"error":{"code":"BACKGROUND_TRANSFER_ACTIVE","message":"This book is being downloaded in the background. Pause that download before changing its voice."}})
        current=voice_details(ident)
        if current["needsAuthorization"]:
            raise APIError(403,{"error":{"code":"VOICE_AUTH_REQUIRED","message":"Authorize OpenReader in the Windows manager to grant document voice changes."}})
        if not current["editable"]:
            raise APIError(403,{"error":"OpenReader does not allow editing this document voice."})
        if body["expectedOverride"]!=current["override"]:
            raise APIError(409,{"error":{"code":"VOICE_OVERRIDE_CHANGED","message":"Voice changed on the PC. Open the selector again."}})
        if chosen not in {row["id"] for row in current["voices"]}:
            raise APIError(400,{"error":"This voice is not in the local Kokoro catalogue."})
        if chosen!=current["voice"]:
            api("/documents/"+ident+"/playback/voice",{"selection":{"provider":"kokoro","model":current["model"],"voice":chosen},
                "expectedOverride":current["override"]},method="PUT")
            with PHONE.lock:PHONE.text_cache=None
        return voice_details(ident)


BOOK_PAGE_LIMIT=200
BOOK_CURSOR_BYTES=1024
BOOK_QUERY_CHARS=512

def valid_book_cursor(value):
    # The upstream cursor is opaque, not a document ID or a URL. Bound the
    # bytes and reject control/surrogate characters without guessing its
    # internal format. urlencode below keeps every delimiter inside one value.
    if not isinstance(value,str) or not value or not value.isprintable() or value!=value.strip():return False
    try:return len(value.encode("utf-8"))<=BOOK_CURSOR_BYTES
    except UnicodeError:return False

def valid_book_query(value):
    if not isinstance(value,str) or len(value)>BOOK_QUERY_CHARS:return False
    if any(ord(c)<32 or 127<=ord(c)<=159 for c in value):return False
    try:value.encode("utf-8")
    except UnicodeError:return False
    return True

def books_page(body):
    if not isinstance(body,dict) or set(body)-{"cursor","limit","q","search"}:
        raise APIError(400,{"error":"Invalid library page request"})
    limit=body.get("limit",BOOK_PAGE_LIMIT)
    cursor=body.get("cursor")
    query=body.get("q","")
    search=body.get("search","filename")
    if type(limit) is not int or not 1<=limit<=BOOK_PAGE_LIMIT:
        raise APIError(400,{"error":"Invalid library page size"})
    if cursor is not None and not valid_book_cursor(cursor):
        raise APIError(400,{"error":"Invalid library cursor"})
    if not valid_book_query(query) or not isinstance(search,str) or search not in ("filename","library"):
        raise APIError(400,{"error":"Invalid library search"})
    params={"limit":limit,"sort":"opened","direction":"desc"}
    if cursor is not None:params["cursor"]=cursor
    if query:
        params["q"]=query
        params["search"]=search
    result=api("/documents?"+urllib.parse.urlencode(params))
    if not isinstance(result,dict) or not isinstance(result.get("data"),list) or len(result["data"])>limit:
        raise APIError(502,{"error":"Invalid library page"})
    data=[]
    for row in result["data"]:
        if not isinstance(row,dict):continue
        ident,name,kind=row.get("id"),row.get("name"),row.get("type")
        if not isinstance(ident,str) or not ID.fullmatch(ident):continue
        if not isinstance(name,str) or not 1<=len(name)<=2048 or any(ord(c)<32 or 127<=ord(c)<=159 for c in name):continue
        try:name.encode("utf-8")
        except UnicodeError:continue
        if not isinstance(kind,str) or not 1<=len(kind)<=64 or not kind.isprintable():continue
        data.append({"id":ident,"name":name,"type":kind})
    raw_cursor=result.get("nextCursor")
    next_cursor=raw_cursor if valid_book_cursor(raw_cursor) else None
    # Old clients keep seeing data and more. A malformed upstream cursor must
    # not be forwarded; signal a partial list instead of claiming completion.
    return {"data":data,"more":raw_cursor is not None and raw_cursor!="","nextCursor":next_cursor}

def dispatch(method,path,body=None):
    if ISOLATED_TEST and path in ("/v1/update","/v1/bridge/update","/v1/bridge/maintenance"):
        raise APIError(403,{"error":"Updates and maintenance disabled in the isolated test bridge."})
    if method=="GET" and path=="/v1/update":
        try: return latest_update(STATE/"updates")
        except UpdateError: raise APIError(503,{"error":"Update is unavailable"}) from None
    if method=="GET" and path=="/v1/bridge/health":
        return {"ok":True,"version":BRIDGE_VERSION,"bridgeId":bridge_identity()}
    if method=="GET" and path=="/v1/bridge/authorization":
        return {**authorization_status(),"bridgeId":bridge_identity()}
    if path=="/v1/bridge/update":
        if method=="GET":return manager_status()
        if method=="POST":return manager_request(body)
    if method=="POST" and path=="/v1/bridge/maintenance":
        return maintenance(body)
    match=re.fullmatch(r"/v1/voice/([a-f0-9]{64})",path)
    if match:
        ident=match.group(1)
        if method=="GET":return voice_details(ident)
        if method=="POST":return change_voice(ident,body)
    if path=="/v1/phone/desktop-demand":
        # Explicit recovery nudge from an active download after a read/relay
        # outage. Check readiness without touching reader state or any job.
        if method!="POST" or body!={"reason":"download"}:raise APIError(400,{"error":"Invalid Desktop demand request"})
        ensure_not_maintaining()
        discover()
        return {"ready":True}
    if path in ("/v1/phone/refresh-preview","/v1/phone/refresh-segment"):
        if method!="POST":raise APIError(400,{"error":"Invalid refresh request"})
        return REFRESH.preview(body) if path.endswith("refresh-preview") else REFRESH.render(body)
    if path in ("/v1/phone/background-start","/v1/phone/background-ready","/v1/phone/background-stop"):
        if method!="POST" or not isinstance(body,dict):raise APIError(400,{"error":"Invalid background request"})
        if path.endswith("background-start"):
            return BACKGROUND.start(doc_id(body.get("documentId")),body.get("renderScope"))
        if path.endswith("background-ready"):return BACKGROUND.ready(body.get("token"),PHONE.ordinal(body.get("ordinal")))
        return BACKGROUND.stop(body.get("token"))
    if path.startswith("/v1/phone/"):
        if path in ("/v1/phone/start","/v1/phone/stop","/v1/phone/download-start"):
            with MAINTENANCE_LOCK:
                if path in ("/v1/phone/start","/v1/phone/download-start"):ensure_not_maintaining()
                return PHONE.path(method,path,body)
        return PHONE.path(method,path,body)
    if method=="GET" and path=="/v1/status":
        base,resource,meta=discover()
        return {"openreader":True,"paired":read_json(STATE/"oauth.json").get("base")==base,"app":"OpenReader Remote"}
    if method=="GET" and path=="/v1/reader":
        state=api("/reader")
        return {k:state.get(k) for k in ("source","open","document","segmentKey","segmentOrdinal","playback","progress")}
    if method=="GET" and path=="/v1/books":return books_page({})
    if method=="POST" and path=="/v1/books/page":return books_page(body)
    match=re.fullmatch(r"/v1/(chapters|bookmarks)/([a-f0-9]{64})",path)
    if method=="GET" and match:
        kind,ident=match.groups()
        r=api("/documents/"+ident+"/"+kind)
        fields=("title","segmentKey","page","startOrdinal","endOrdinal") if kind=="chapters" else ("label","segmentKey","segmentOrdinal")
        return {"data":[{k:x.get(k) for k in fields} for x in r.get("data",[])]}
    if method=="POST" and path=="/v1/command":
        if not isinstance(body,dict): raise APIError(400,{"error":"Invalid request"})
        kind=body.get("type")
        if kind in ("previous","next"):
            return skip_sentence(doc_id(body.get("documentId")), -1 if kind=="previous" else 1)
        if kind not in ("goto","play","pause"): raise APIError(400,{"error":"Unsupported command"})
        cmd={"type":kind,"documentId":doc_id(body.get("documentId"))}
        if kind=="goto":
            at=body.get("at"); page=body.get("page")
            if isinstance(at,str) and 0<len(at)<=512: cmd["at"]=at
            elif type(page) is int and 1<=page<=999999: cmd["page"]=page
            elif at is not None or page is not None: raise APIError(400,{"error":"Invalid location"})
        return {"outcome":api("/reader/commands",cmd).get("outcome")}
    raise APIError(404,{"error":"Not found"})
class BoundedBridgeServer(http.server.ThreadingHTTPServer):
    """Bound accepted sockets, including clients that never send headers."""
    request_queue_size=32
    def __init__(self,address,handler,*,max_connections=24,idle_timeout=15):
        self._slots=threading.BoundedSemaphore(max_connections)
        self.idle_timeout=idle_timeout
        super().__init__(address,handler)
    def get_request(self):
        request,client=super().get_request()
        request.settimeout(self.idle_timeout)
        return request,client
    def process_request(self,request,client_address):
        if not self._slots.acquire(blocking=False):
            # Do not let a slow reader hold the accept loop while overloaded.
            try:
                request.settimeout(0.1)
                request.sendall(b"HTTP/1.1 503 Service Unavailable\r\nConnection: close\r\nContent-Length: 0\r\n\r\n")
            except OSError:pass
            self.shutdown_request(request);return
        try:super().process_request(request,client_address)
        except BaseException:
            self._slots.release();raise
    def process_request_thread(self,request,client_address):
        try:super().process_request_thread(request,client_address)
        finally:self._slots.release()

class Handler(http.server.BaseHTTPRequestHandler):
    server_version="OpenReaderRemote/1.0"
    def log_message(self,*args): pass
    def answer(self,status,data):
        raw=json.dumps(data,ensure_ascii=False).encode("utf-8")
        self.send_response(status);self.send_header("Content-Type","application/json; charset=utf-8");self.send_header("Cache-Control","no-store");self.send_header("Content-Length",str(len(raw)));self.end_headers()
        try: self.wfile.write(raw)
        except (BrokenPipeError,ConnectionResetError): pass
    def run(self):
        expected=("Bearer "+key()).encode("ascii")
        supplied=self.headers.get("Authorization","").encode("latin-1",errors="replace")
        if not hmac.compare_digest(supplied,expected): self.answer(401,{"error":"Invalid pairing key"});return
        try:
            body=None
            if self.command=="POST":
                n=int(self.headers.get("Content-Length","0"))
                if not 0<n<=4096: raise APIError(400,{"error":"Invalid body size"})
                body=json.loads(self.rfile.read(n))
            if "?" in self.path: raise APIError(400,{"error":"Unexpected query"})
            update=re.fullmatch(r"/v1/update/apk/([a-f0-9]{64})",self.path)
            if self.command=="GET" and update:
                try: raw=update_payload(STATE/"updates",update.group(1))
                except FileNotFoundError: raise APIError(404,{"error":"Update no longer available"}) from None
                except UpdateError: raise APIError(503,{"error":"Update integrity check failed"}) from None
                self.send_response(200);self.send_header("Content-Type","application/vnd.android.package-archive");self.send_header("Content-Length",str(len(raw)));self.send_header("Cache-Control","no-store");self.end_headers()
                try: self.wfile.write(raw)
                except (BrokenPipeError,ConnectionResetError): pass
                return
            background=re.fullmatch(r"/v1/phone/background-segment/([A-Za-z0-9_-]{32})/([0-9]{1,8})",self.path)
            if self.command=="GET" and background:
                BACKGROUND.relay(self,background.group(1),int(background.group(2)));return
            segment=re.fullmatch(r"/v1/phone/segment/([A-Za-z0-9_-]{32})/([0-9]{1,8})",self.path)
            if self.command=="GET" and segment:
                PHONE.segment_relay(self,segment.group(1),int(segment.group(2)));return
            audio=re.fullmatch(r"/v1/phone/audio/([A-Za-z0-9_-]{32})",self.path)
            if self.command=="GET" and audio:
                PHONE.relay(self,audio.group(1));return
            # Scope wake permission to this authenticated demand request only.
            # Status, update, browsing, pause/stop, and malformed/non-POST calls
            # never start Desktop. The route validates the request before api().
            DESKTOP_RECOVERY.demand=self.command=="POST" and self.path in DESKTOP_RECOVERY_PATHS and isinstance(body,dict)
            try:self.answer(200,dispatch(self.command,self.path,body))
            finally:DESKTOP_RECOVERY.demand=False
        except (socket.timeout,BrokenPipeError,ConnectionResetError): return
        except APIError as e: self.answer(e.status,e.data)
        except (ValueError,TypeError): self.answer(400,{"error":"Invalid request"})
        except Exception: self.answer(500,{"error":"Bridge error; check PC"})
    do_GET=run
    do_POST=run
def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=["serve","authorize","pair","rotate","check","auth-status"])
    args=p.parse_args()
    if args.command=="authorize": authorize()
    elif args.command=="pair":
        print("Pairing key (keep private):",key())
    elif args.command=="rotate":
        save_json(STATE/"pairing.json",{"key":secrets.token_urlsafe(32)});print("Pairing key rotated. Reopen pairing on PC.")
    elif args.command=="check":
        print(json.dumps(dispatch("GET","/v1/status")))
    elif args.command=="auth-status":
        print(json.dumps(authorization_status()))
    else:
        key()
        print(f"OpenReader Remote bridge: http://127.0.0.1:{BRIDGE_PORT} (loopback only; isolated test={ISOLATED_TEST})")
        threading.Thread(target=PHONE.sweep,daemon=True).start()
        threading.Thread(target=BACKGROUND.sweep,daemon=True).start()
        BoundedBridgeServer(("127.0.0.1",BRIDGE_PORT),Handler).serve_forever()
if __name__=="__main__": main()
