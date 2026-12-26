from __future__ import annotations
import argparse, hmac, http.server, json, os, re, secrets, threading, time, urllib.error, urllib.parse, urllib.request, webbrowser
from pathlib import Path

STATE = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "OpenReaderRemote"
PORT_FILE = Path(os.environ.get("APPDATA", "")) / "OpenReader" / "app-port"
SCOPES = "reader:read reader:control documents:read audio:generate offline_access"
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
    tmp=path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data),encoding="utf-8")
    tmp.replace(path)
def key():
    with LOCK:
        p=STATE/"pairing.json"
        if not p.exists(): save_json(p,{"key":secrets.token_urlsafe(32)})
        return read_json(p)["key"]
def http_json(url, *, form=None, obj=None, bearer=None, timeout=70):
    h={"Accept":"application/json"}; data=None
    if form is not None: data=urllib.parse.urlencode(form).encode(); h["Content-Type"]="application/x-www-form-urlencoded"
    if obj is not None: data=json.dumps(obj).encode(); h["Content-Type"]="application/json"
    if bearer: h["Authorization"]="Bearer "+bearer
    req=urllib.request.Request(url,data=data,headers=h)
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
        raise APIError(503,{"error":"OpenReader is unavailable. Open Desktop and try again."}) from None
def discover():
    try: port=int(PORT_FILE.read_text().strip())
    except (OSError, ValueError): raise APIError(503,{"error":"Start OpenReader Desktop first."})
    if not 1<=port<=65535: raise APIError(503,{"error":"OpenReader port is invalid."})
    base=f"http://127.0.0.1:{port}"
    meta=http_json(base+"/.well-known/oauth-authorization-server/api/auth",timeout=5)
    resource=base+"/api/v1"
    for name in ("registration_endpoint","device_authorization_endpoint","token_endpoint"):
        if not str(meta.get(name,"")).startswith(base+"/api/auth/"):
            raise APIError(503,{"error":"Unexpected OpenReader OAuth endpoint."})
    return base,resource,meta
def authorize():
    base,resource,meta=discover()
    client=http_json(meta["registration_endpoint"],obj={"client_name":"OpenReader Remote","application_type":"native","redirect_uris":["http://127.0.0.1:8770/callback"],"token_endpoint_auth_method":"none","grant_types":["authorization_code","refresh_token","urn:ietf:params:oauth:grant-type:device_code"],"response_types":["code"],"scope":SCOPES,"resources":[resource]})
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
            store_token(base,cid,token)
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
def store_token(base,cid,token,old=None):
    data={"base":base,"client_id":cid,"access_token":token["access_token"],"expires_at":time.time()+token.get("expires_in",3600),"refresh_token":token.get("refresh_token") or (old or {}).get("refresh_token")}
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
        return store_token(base,d["client_id"],t,d)["access_token"]
def api(path,obj=None):
    base,resource,meta=discover()
    t=token_for(base,resource,meta)
    return http_json(resource+path,obj=obj,bearer=t)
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
from phone_stream import PhoneStream
from update_channel import latest as latest_update, payload as update_payload, UpdateError
PHONE=PhoneStream(api,APIError,doc_id,OPENER,read_json,save_json,STATE)

def dispatch(method,path,body=None):
    if method=="GET" and path=="/v1/update":
        try: return latest_update(STATE/"updates")
        except UpdateError: raise APIError(503,{"error":"Update is unavailable"}) from None
    if path.startswith("/v1/phone/"):
        return PHONE.path(method,path,body)
    if method=="GET" and path=="/v1/status":
        base,resource,meta=discover()
        return {"openreader":True,"paired":read_json(STATE/"oauth.json").get("base")==base,"app":"OpenReader Remote"}
    if method=="GET" and path=="/v1/reader":
        state=api("/reader")
        return {k:state.get(k) for k in ("source","open","document","segmentKey","segmentOrdinal","playback","progress")}
    if method=="GET" and path=="/v1/books":
        r=api("/documents?limit=200&sort=opened&direction=desc")
        return {"data":[{k:x.get(k) for k in ("id","name","type")} for x in r.get("data",[])],"more":bool(r.get("nextCursor"))}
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
class Handler(http.server.BaseHTTPRequestHandler):
    server_version="OpenReaderRemote/1.0"
    def log_message(self,*args): pass
    def answer(self,status,data):
        raw=json.dumps(data,ensure_ascii=False).encode("utf-8")
        self.send_response(status);self.send_header("Content-Type","application/json; charset=utf-8");self.send_header("Cache-Control","no-store");self.send_header("Content-Length",str(len(raw)));self.end_headers()
        try: self.wfile.write(raw)
        except (BrokenPipeError,ConnectionResetError): pass
    def run(self):
        expected="Bearer "+key()
        if not hmac.compare_digest(self.headers.get("Authorization",""),expected): self.answer(401,{"error":"Invalid pairing key"});return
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
            segment=re.fullmatch(r"/v1/phone/segment/([A-Za-z0-9_-]{32})/([0-9]{1,8})",self.path)
            if self.command=="GET" and segment:
                PHONE.segment_relay(self,segment.group(1),int(segment.group(2)));return
            audio=re.fullmatch(r"/v1/phone/audio/([A-Za-z0-9_-]{32})",self.path)
            if self.command=="GET" and audio:
                PHONE.relay(self,audio.group(1));return
            self.answer(200,dispatch(self.command,self.path,body))
        except APIError as e: self.answer(e.status,e.data)
        except (ValueError,TypeError): self.answer(400,{"error":"Invalid request"})
        except Exception: self.answer(500,{"error":"Bridge error; check PC"})
    do_GET=run
    do_POST=run
def main():
    p=argparse.ArgumentParser()
    p.add_argument("command",choices=["serve","authorize","pair","rotate","check"])
    args=p.parse_args()
    if args.command=="authorize": authorize()
    elif args.command=="pair":
        print("Pairing key (keep private):",key())
    elif args.command=="rotate":
        save_json(STATE/"pairing.json",{"key":secrets.token_urlsafe(32)});print("Pairing key rotated. Reopen pairing on PC.")
    elif args.command=="check":
        print(json.dumps(dispatch("GET","/v1/status")))
    else:
        key()
        print("OpenReader Remote bridge: http://127.0.0.1:8770 (loopback only)")
        threading.Thread(target=PHONE.sweep,daemon=True).start()
        http.server.ThreadingHTTPServer(("127.0.0.1",8770),Handler).serve_forever()
if __name__=="__main__": main()

