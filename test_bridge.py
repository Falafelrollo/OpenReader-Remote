import json, socket, tempfile, threading, time, unittest, urllib.request, urllib.error
from pathlib import Path
from unittest.mock import patch
import bridge
class Tests(unittest.TestCase):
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

