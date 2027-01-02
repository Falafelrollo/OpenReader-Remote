import json, os, socket, subprocess, sys, tempfile, threading, time, unittest, urllib.request, urllib.error
from pathlib import Path
from unittest.mock import patch
import bridge
class Tests(unittest.TestCase):
 def test_refresh_timeout_and_slow_response(self):
  path="/documents/"+"a"*64+"/playback/pronunciation-refresh";body={"action":"render"}
  with patch.object(bridge,"discover",return_value=("http://127.0.0.1:99","http://127.0.0.1:99/api/v1",{})),patch.object(bridge,"token_for",return_value="fake"),patch.object(bridge,"http_json",return_value={"ok":True}) as http:
   self.assertEqual(bridge.api(path,body),{"ok":True})
   self.assertGreater(http.call_args.kwargs["timeout"],105)
   bridge.api("/me");self.assertNotIn("timeout",http.call_args.kwargs)
  for error in [TimeoutError(),urllib.error.URLError(TimeoutError())]:
   with patch.object(bridge.OPENER,"open",side_effect=error):
    with self.assertRaises(bridge.APIError) as caught:bridge.http_json("http://127.0.0.1:99",timeout=bridge.REFRESH_UPSTREAM_TIMEOUT)
    self.assertEqual(caught.exception.status,504)
    self.assertEqual(caught.exception.data["error"]["code"],"PRONUNCIATION_REFRESH_TIMEOUT")
  # The threshold is simulated (no real 150-second wait); a response slower
  # than the ordinary bridge budget is accepted by the refresh path.
  def slow(_request,timeout):
   if timeout<91:raise TimeoutError()
   import io
   return io.BytesIO(b'{"ok":true}')
  with patch.object(bridge.OPENER,"open",side_effect=slow):
   self.assertEqual(bridge.http_json("http://127.0.0.1:99",timeout=bridge.REFRESH_UPSTREAM_TIMEOUT),{"ok":True})
   with self.assertRaises(bridge.APIError) as old:bridge.http_json("http://127.0.0.1:99")
   self.assertEqual(old.exception.status,503)
 def test_isolated_bridge_cannot_use_production_profile_or_port(self):
  with tempfile.TemporaryDirectory() as d:
   env={**os.environ,"APPDATA":d,"LOCALAPPDATA":d,"OPENREADER_REMOTE_ISOLATED_TEST":"1"}
   check="""import pathlib, sys
sys.path.insert(0,str(pathlib.Path.cwd()))
import bridge
from unittest.mock import patch
assert bridge.STATE.name=='OpenReaderRemoteSelectiveRefreshTest' and bridge.PORT_FILE.parent.name=='OpenReaderSelectiveRefreshTest' and bridge.BRIDGE_PORT==8771
assert bridge.PHONE.state==bridge.STATE and bridge.REFRESH.state==bridge.STATE
prod=pathlib.Path(bridge.PORT_FILE.parent.parent/'OpenReader'/'app-port');prod.parent.mkdir();prod.write_text('4242')
with patch.object(bridge,'http_json') as http:
 try:bridge.discover();raise AssertionError('missing test profile accepted')
 except bridge.APIError as e:assert e.status==503
 http.assert_not_called();bridge.PORT_FILE.parent.mkdir();bridge.PORT_FILE.write_text('4242')
 try:bridge.discover();raise AssertionError('production port accepted')
 except bridge.APIError as e:assert e.status==503
 http.assert_not_called();bridge.PORT_FILE.write_text('4343');http.return_value={k:'http://127.0.0.1:4343/api/auth/x' for k in ('registration_endpoint','device_authorization_endpoint','token_endpoint')}
 assert bridge.discover()[0]=='http://127.0.0.1:4343'
for path in ('/v1/update','/v1/bridge/update','/v1/bridge/maintenance'):
 try:bridge.dispatch('GET',path);raise AssertionError('test management permitted')
 except bridge.APIError as e:assert e.status==403
"""
   subprocess.run([sys.executable,"-B","-c",check],cwd=Path(__file__).parent,env=env,check=True)

 def test_valid_paths(self):
  with patch.object(bridge,"api") as api:
   api.return_value={"source":"live","document":{"id":"a"*64},"selection":"secret","sentence":"hidden","playback":"playing"}
   r=bridge.dispatch("GET","/v1/reader")
   self.assertEqual(r["playback"],"playing");self.assertNotIn("sentence",r);self.assertNotIn("selection",r)
   api.assert_called_once_with("/reader")
 def test_commands(self):
  with patch.object(bridge,"api",return_value={"outcome":"done"}) as api:
   r=bridge.dispatch("POST","/v1/command",{"type":"play","documentId":"a"*64})
   self.assertEqual(r,{"outcome":"done"})
   api.assert_called_once_with("/reader/commands",{"type":"play","documentId":"a"*64})
  for b in [{"type":"delete","documentId":"a"*64},{"type":"play","documentId":"other"},{"type":"goto","documentId":"a"*64,"at":"x"*513}]:
   with self.assertRaises(bridge.APIError): bridge.dispatch("POST","/v1/command",b)
 def test_skip(self):
  ident="a"*64
  state={"source":"live","document":{"id":ident},"segmentOrdinal":2,"segmentKey":"second"}
  plan={"status":"ready","segments":[{"ordinal":1,"segmentKey":"first","text":"private"},{"ordinal":2,"segmentKey":"second"},{"ordinal":3,"segmentKey":"third"}]}
  for kind,target in [("next","third"),("previous","first")]:
   with patch.object(bridge,"api",side_effect=[state,plan,state,{"outcome":"done"}]) as api:
    self.assertEqual(bridge.dispatch("POST","/v1/command",{"type":kind,"documentId":ident}),{"outcome":"done"})
    api.assert_called_with("/reader/commands",{"type":"goto","documentId":ident,"at":target})
  with patch.object(bridge,"api",side_effect=[state,plan,{**state,"segmentKey":"changed"}]) as api:
   self.assertEqual(bridge.dispatch("POST","/v1/command",{"type":"next","documentId":ident}),{"outcome":"not_found"})
   self.assertEqual(api.call_count,3)
  with patch.object(bridge,"api",side_effect=[state,{**plan,"segments":plan["segments"][:2]},state]) as api:
   self.assertEqual(bridge.dispatch("POST","/v1/command",{"type":"next","documentId":ident}),{"outcome":"boundary"})
 def test_not_proxy(self):
  for method,path in [("GET","/api/auth"),("GET","/v1/documents"),("POST","/v1/books"),("GET","/v1/chapters/../../auth")]:
   with self.assertRaises(bridge.APIError):bridge.dispatch(method,path)
 def test_desktop_recovery_requires_demand_and_safe_process_state(self):
  exe=Path("test")/"OpenReader Desktop.exe"
  with patch.object(bridge,"desktop_recovery_config",return_value=exe),patch.object(bridge,"ensure_not_maintaining"),patch.object(bridge,"desktop_port_busy",return_value=False) as port,patch.object(bridge,"desktop_process_running",return_value=False) as running,patch.object(bridge.subprocess,"Popen") as start,patch.object(bridge,"DESKTOP_RECOVERY_ATTEMPTS",[]),patch.object(bridge,"ISOLATED_TEST",False):
   bridge.DESKTOP_RECOVERY.demand=False
   try:
    self.assertFalse(bridge.request_desktop_recovery());start.assert_not_called()
    bridge.DESKTOP_RECOVERY.demand=True
    for value in (True,None):
     running.return_value=value
     self.assertFalse(bridge.request_desktop_recovery())
    running.return_value=False;port.return_value=True
    self.assertFalse(bridge.request_desktop_recovery());start.assert_not_called()
    port.return_value=False
    with patch.object(bridge,"ISOLATED_TEST",True):self.assertFalse(bridge.request_desktop_recovery())
    with patch.object(bridge,"desktop_recovery_config",return_value=None):self.assertFalse(bridge.request_desktop_recovery())
    with patch.object(bridge,"ensure_not_maintaining",side_effect=bridge.APIError(503,{})):
     with self.assertRaises(bridge.APIError):bridge.request_desktop_recovery()
    self.assertTrue(bridge.request_desktop_recovery())
    args=start.call_args.args[0]
    self.assertEqual(args,[str(exe),"--user-data-dir="+str(bridge.PORT_FILE.parent)])
    self.assertFalse(bridge.request_desktop_recovery());start.assert_called_once()
   finally:bridge.DESKTOP_RECOVERY.demand=False

 def test_desktop_recovery_bounded_concurrent_and_crash_limit(self):
  exe=Path("test")/"OpenReader Desktop.exe"
  with patch.object(bridge,"desktop_recovery_config",return_value=exe),patch.object(bridge,"ensure_not_maintaining"),patch.object(bridge,"desktop_port_busy",return_value=False),patch.object(bridge,"desktop_process_running",return_value=False),patch.object(bridge.subprocess,"Popen",side_effect=OSError("test")) as start,patch.object(bridge,"DESKTOP_RECOVERY_ATTEMPTS",[]),patch.object(bridge,"ISOLATED_TEST",False),patch.object(bridge.time,"monotonic") as clock:
   bridge.DESKTOP_RECOVERY.demand=True
   try:
    clock.return_value=100
    with bridge.DESKTOP_RECOVERY_LOCK:self.assertFalse(bridge.request_desktop_recovery())
    for value in (100,110,220,340,500):
     clock.return_value=value;self.assertFalse(bridge.request_desktop_recovery())
    self.assertEqual(start.call_count,3)
    clock.return_value=2000;self.assertFalse(bridge.request_desktop_recovery())
    self.assertEqual(start.call_count,4)
   finally:bridge.DESKTOP_RECOVERY.demand=False

 def test_desktop_recovery_authenticated_demand_routes(self):
  exe=Path("test")/"OpenReader Desktop.exe"
  def missing(*args,**kwargs):raise bridge.APIError(503,{"error":"Desktop unavailable"})
  with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"discover_desktop",side_effect=missing),patch.object(bridge,"desktop_recovery_config",return_value=exe),patch.object(bridge,"ensure_not_maintaining"),patch.object(bridge,"desktop_port_busy",return_value=False),patch.object(bridge,"desktop_process_running",return_value=False),patch.object(bridge.subprocess,"Popen") as start,patch.object(bridge,"DESKTOP_RECOVERY_ATTEMPTS",[]),patch.object(bridge,"ISOLATED_TEST",False):
   ser=bridge.BoundedBridgeServer(("127.0.0.1",0),bridge.Handler)
   t=threading.Thread(target=ser.serve_forever,daemon=True);t.start()
   base="http://127.0.0.1:"+str(ser.server_port)
   bearer="Bearer "+bridge.key()
   def request(path,body=None,auth=bearer):
    data=None if body is None else json.dumps(body).encode()
    return urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers={"Authorization":auth,"Content-Type":"application/json"}),timeout=3)
   try:
    for path,body,auth,status in [
     ("/v1/phone/download-plan",{"documentId":"a"*64},"Bearer bad",401),
     ("/v1/status",None,bearer,503),
     ("/v1/phone/download-plan",{"documentId":"bad"},bearer,400),
     ("/v1/phone/prepare",{"documentId":"a"*64},bearer,503),
     ("/v1/phone/download-plan",None,bearer,400),
    ]:
     with self.assertRaises(urllib.error.HTTPError) as caught:request(path,body,auth)
     self.assertEqual(caught.exception.code,status)
    start.assert_not_called()
    for _ in range(2):
     with self.assertRaises(urllib.error.HTTPError) as caught:request("/v1/phone/download-plan",{"documentId":"a"*64})
     self.assertEqual(caught.exception.code,503)
    start.assert_called_once()
   finally:ser.shutdown();ser.server_close();t.join()

 def test_desktop_recovery_explicit_queue_demand_not_checkpoint(self):
  exe=Path("test")/"OpenReader Desktop.exe"
  def missing(*args,**kwargs):raise bridge.APIError(503,{"error":"Desktop unavailable"})
  with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"discover_desktop",side_effect=missing),patch.object(bridge,"desktop_recovery_config",return_value=exe),patch.object(bridge,"ensure_not_maintaining"),patch.object(bridge,"desktop_port_busy",return_value=False),patch.object(bridge,"desktop_process_running",return_value=False),patch.object(bridge.subprocess,"Popen") as start,patch.object(bridge,"DESKTOP_RECOVERY_ATTEMPTS",[]),patch.object(bridge,"ISOLATED_TEST",False):
   # Force real Handler scope to be tested even with a valid checkpoint token.
   original=bridge.dispatch
   def dispatch(method,path,body):
    if path in ("/v1/phone/segment-tick","/v1/phone/tick","/v1/phone/stop"):
     return bridge.discover()
    return original(method,path,body)
   with patch.object(bridge,"dispatch",side_effect=dispatch),patch.object(bridge.PHONE,"segment_relay",side_effect=lambda *a:bridge.discover()),patch.object(bridge.BACKGROUND,"relay",side_effect=lambda *a:bridge.discover()):
    ser=bridge.BoundedBridgeServer(("127.0.0.1",0),bridge.Handler)
    t=threading.Thread(target=ser.serve_forever,daemon=True);t.start()
    base="http://127.0.0.1:"+str(ser.server_port)
    def request(path,body=None):
     data=None if body is None else json.dumps(body).encode()
     return urllib.request.urlopen(urllib.request.Request(base+path,data=data,headers={"Authorization":"Bearer "+bridge.key(),"Content-Type":"application/json"}),timeout=3)
    try:
     for path,body,status in [
      ("/v1/chapters/"+"a"*64,None,503),
      ("/v1/phone/segment/"+"a"*32+"/1",None,503),
      ("/v1/phone/background-segment/"+"a"*32+"/1",None,503),
      ("/v1/phone/segment-tick",{"token":"a"*32,"ordinal":1},503),
      ("/v1/phone/tick",{"token":"a"*32,"positionMs":50},503),
      ("/v1/phone/stop",{"token":"a"*32},503),
      ("/v1/phone/desktop-demand",{"reason":"download","executable":"evil"},400),
     ]:
      with self.assertRaises(urllib.error.HTTPError) as caught:request(path,body)
      self.assertEqual(caught.exception.code,status,path)
     start.assert_not_called()
     with self.assertRaises(urllib.error.HTTPError) as caught:request("/v1/phone/desktop-demand",{"reason":"download"})
     self.assertEqual(caught.exception.code,503);start.assert_called_once()
    finally:ser.shutdown();ser.server_close();t.join()

 def test_pairing_gate(self):
  with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"dispatch",return_value={"ok":True}) as dispatch:
   ser=bridge.http.server.ThreadingHTTPServer(("127.0.0.1",0),bridge.Handler)
   t=threading.Thread(target=ser.serve_forever,daemon=True);t.start()
   url="http://127.0.0.1:"+str(ser.server_port)+"/v1/status"
   try:
    for auth in ["","Bearer incorrect"]:
     with self.assertRaises(urllib.error.HTTPError) as err:urllib.request.urlopen(urllib.request.Request(url,headers={"Authorization":auth}))
     self.assertEqual(err.exception.code,401)
    dispatch.assert_not_called()
    with urllib.request.urlopen(urllib.request.Request(url,headers={"Authorization":"Bearer "+bridge.key()})) as r:self.assertEqual(json.load(r),{"ok":True})
   finally:ser.shutdown();ser.server_close();t.join()
 def test_bounded_connections_and_idle_timeout(self):
  with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"dispatch",return_value={"ok":True}) as dispatch:
   ser=bridge.BoundedBridgeServer(("127.0.0.1",0),bridge.Handler,max_connections=1,idle_timeout=0.25)
   t=threading.Thread(target=ser.serve_forever,daemon=True);t.start()
   addr=("127.0.0.1",ser.server_port)
   try:
    with socket.create_connection(addr,timeout=2) as idle:
     idle.sendall(b"GET /v1/status HTTP/1.1\r\n")
     # First connection occupied; a second gets a bounded retryable response.
     with socket.create_connection(addr,timeout=2) as extra:
      self.assertIn(b"503 Service Unavailable",extra.recv(4096))
     dispatch.assert_not_called()
     self.assertEqual(idle.recv(4096),b"") # read timeout closed incomplete headers
    url="http://127.0.0.1:"+str(ser.server_port)+"/v1/status"
    request=urllib.request.Request(url,headers={"Authorization":"Bearer "+bridge.key()})
    for i in range(10):
     try:
      with urllib.request.urlopen(request,timeout=2) as response:self.assertEqual(json.load(response),{"ok":True})
      break
     except urllib.error.HTTPError as error:
      if error.code!=503 or i==9:raise
      time.sleep(0.05)
    dispatch.assert_called_once()
   finally:ser.shutdown();ser.server_close();t.join()
 def test_socket_timeout_is_not_render_deadline(self):
  with tempfile.TemporaryDirectory() as d,patch.object(bridge,"STATE",Path(d)),patch.object(bridge,"dispatch") as dispatch:
   def rendering(*args):time.sleep(0.35);return {"ok":True}
   dispatch.side_effect=rendering
   ser=bridge.BoundedBridgeServer(("127.0.0.1",0),bridge.Handler,idle_timeout=0.1)
   t=threading.Thread(target=ser.serve_forever,daemon=True);t.start()
   try:
    url="http://127.0.0.1:"+str(ser.server_port)+"/v1/status"
    request=urllib.request.Request(url,headers={"Authorization":"Bearer "+bridge.key()})
    with urllib.request.urlopen(request,timeout=2) as response:self.assertEqual(json.load(response),{"ok":True})
   finally:ser.shutdown();ser.server_close();t.join()
if __name__=="__main__":unittest.main()

