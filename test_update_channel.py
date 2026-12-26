import hashlib, json, tempfile, threading, unittest, urllib.request, urllib.error
from pathlib import Path
from unittest.mock import patch
import bridge
from update_channel import latest,payload,UpdateError

class UpdateTests(unittest.TestCase):
 def setUp(self):
  self.temp=tempfile.TemporaryDirectory()
  self.root=Path(self.temp.name)
  self.data=b"synthetic APK test bytes"
  self.digest=hashlib.sha256(self.data).hexdigest()
  self.meta={"package":"de.rollo.openreaderremote","versionCode":15,"versionName":"2.11","sha256":self.digest,"size":len(self.data),"commit":"a"*40}
 def tearDown(self): self.temp.cleanup()
 def publish(self,changes=None):
  self.root.mkdir(parents=True,exist_ok=True)
  (self.root/(self.digest+".apk")).write_bytes(self.data)
  (self.root/"latest.json").write_text(json.dumps(self.meta| (changes or {})),encoding="utf-8")
 def test_missing_and_valid(self):
  self.assertEqual(latest(self.root),{"available":False})
  self.publish()
  self.assertEqual(latest(self.root),self.meta|{"available":True})
  self.assertEqual(payload(self.root,self.digest),self.data)
 def test_invalid_metadata(self):
  for change in ({"package":"other"},{"sha256":"../secret"},{"size":True},{"versionCode":0},{"commit":"bad"},{"versionName":"other"}):
   self.publish(change)
   with self.assertRaises(UpdateError): latest(self.root)
 def test_corruption_and_wrong_digest(self):
  self.publish()
  with self.assertRaises(FileNotFoundError):payload(self.root,"../secret")
  with self.assertRaises(FileNotFoundError):payload(self.root,"b"*64)
  (self.root/(self.digest+".apk")).write_bytes(b"x"*len(self.data))
  with self.assertRaises(UpdateError):payload(self.root,self.digest)
 def test_authenticated_http(self):
  with patch.object(bridge,"STATE",self.root):
   self.root=self.root/"updates";self.publish()
   server=bridge.http.server.ThreadingHTTPServer(("127.0.0.1",0),bridge.Handler)
   t=threading.Thread(target=server.serve_forever,daemon=True);t.start()
   base="http://127.0.0.1:"+str(server.server_port)
   try:
    for path in ("/v1/update","/v1/update/apk/"+self.digest):
     with self.assertRaises(urllib.error.HTTPError) as err:urllib.request.urlopen(base+path)
     self.assertEqual(err.exception.code,401)
    headers={"Authorization":"Bearer "+bridge.key()}
    with urllib.request.urlopen(urllib.request.Request(base+"/v1/update",headers=headers)) as r:self.assertEqual(json.load(r),self.meta|{"available":True})
    with urllib.request.urlopen(urllib.request.Request(base+"/v1/update/apk/"+self.digest,headers=headers)) as r:
     self.assertEqual(r.headers.get("Content-Type"),"application/vnd.android.package-archive");self.assertEqual(r.read(),self.data)
    with self.assertRaises(urllib.error.HTTPError) as err:urllib.request.urlopen(urllib.request.Request(base+"/v1/update/apk/"+"b"*64,headers=headers))
    self.assertEqual(err.exception.code,404)
   finally: server.shutdown();server.server_close();t.join()

if __name__=="__main__":unittest.main()
