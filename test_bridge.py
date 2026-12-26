import json, tempfile, threading, unittest, urllib.request, urllib.error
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
if __name__=="__main__":unittest.main()

