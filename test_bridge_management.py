"""Isolated bridge manager/voice contract regression tests, no live PC or book access."""
import json, tempfile, time, threading, unittest, urllib.request, urllib.error
from pathlib import Path
from unittest.mock import patch, Mock
import bridge

ID="a"*64
KEY="x"*43
NEXT_VERSION=bridge.BRIDGE_VERSION.split(".")[0]+"."+str(int(bridge.BRIDGE_VERSION.split(".")[1])+1)
OTHER_VERSION=bridge.BRIDGE_VERSION.split(".")[0]+"."+str(int(bridge.BRIDGE_VERSION.split(".")[1])+2)

class ManagementTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.state=Path(self.temp.name)
        self.state_patch=patch.object(bridge,"STATE",self.state);self.state_patch.start()
        self.phone=Mock(lock=threading.RLock(),session=None,closing=0,text_cache={"old":True})
        self.phone_patch=patch.object(bridge,"PHONE",self.phone);self.phone_patch.start()
        self.maintenance_patch=patch.object(bridge,"MAINTENANCE_UNTIL",0);self.maintenance_patch.start()
    def tearDown(self):
        self.maintenance_patch.stop();self.phone_patch.stop();self.state_patch.stop();self.temp.cleanup()
    def status(self,**changes):
        status={"managed":True,"version":bridge.BRIDGE_VERSION,"updated":time.time(),"state":"available","availableVersion":NEXT_VERSION,"message":"private hidden"}
        status.update(changes);bridge.save_json(bridge.manager_dir()/"status.json",status)
    def test_manager_status_and_freshness(self):
        self.assertFalse(bridge.dispatch("GET","/v1/bridge/update")["managed"])
        self.status()
        result=bridge.dispatch("GET","/v1/bridge/update")
        self.assertTrue(result["managed"]);self.assertEqual(result["availableVersion"],NEXT_VERSION)
        self.assertNotIn("private hidden",str(result))
        self.status(updated=time.time()-60);self.assertFalse(bridge.manager_status()["managerOnline"])
        self.status(managed=False);self.assertFalse(bridge.manager_status()["managed"])
        self.status(version="1.0");self.assertFalse(bridge.manager_status()["managed"])
        health=bridge.dispatch("GET","/v1/bridge/health")
        self.assertEqual(health,{"ok":True,"version":bridge.BRIDGE_VERSION,"bridgeId":bridge.bridge_identity()})
        bridge.save_json(self.state/"pairing.json",{"key":"x"*43})
        self.assertEqual(bridge.bridge_identity(),health["bridgeId"])
    def test_manager_requests(self):
        self.status()
        with self.assertRaises(bridge.APIError):bridge.manager_request({"action":"install","version":OTHER_VERSION})
        with self.assertRaises(bridge.APIError):bridge.manager_request({"action":"install","version":NEXT_VERSION,"url":"https://example.invalid"})
        r=bridge.manager_request({"action":"install","version":NEXT_VERSION})
        self.assertEqual(r["state"],"waiting");self.assertTrue(r["requestPending"]);self.assertTrue(bridge.manager_status()["requestPending"])
        request=bridge.read_json(bridge.manager_dir()/"request.json")
        self.assertEqual(request["version"],NEXT_VERSION);self.assertRegex(request["id"],r"^[a-f0-9]{32}$")
        with self.assertRaises(bridge.APIError):bridge.manager_request({"action":"check"})
        (bridge.manager_dir()/"last-request.txt").write_text(request["id"]);self.assertFalse(bridge.manager_status()["requestPending"])
        self.assertEqual(bridge.manager_request({"action":"check"})["state"],"checking")
        request=bridge.read_json(bridge.manager_dir()/"request.json")
        request["created"]=time.time()-301;bridge.save_json(bridge.manager_dir()/"request.json",request)
        self.assertEqual(bridge.manager_request({"action":"check"})["state"],"checking")
        bridge.save_json(bridge.manager_dir()/"request.json",{"created":time.time()});self.assertIsNone(bridge.manager_status()["requestPending"])
    def test_no_downgrade(self):
        self.status(availableVersion="2.21")
        with self.assertRaises(bridge.APIError):bridge.manager_request({"action":"install","version":"2.21"})
    def test_maintenance_lock(self):
        bridge.save_json(bridge.manager_dir()/"manager.json",{"key":KEY})
        with self.assertRaises(bridge.APIError) as denied:bridge.maintenance({"managerKey":"wrong","action":"lock"})
        self.assertEqual(denied.exception.status,403)
        self.phone.session={"doc":ID}
        with self.assertRaises(bridge.APIError) as active:bridge.maintenance({"managerKey":KEY,"action":"lock"})
        self.assertEqual(active.exception.status,409)
        self.phone.session=None;self.phone.closing=1
        with self.assertRaises(bridge.APIError):bridge.maintenance({"managerKey":KEY,"action":"lock"})
        self.phone.closing=0
        self.assertEqual(bridge.maintenance({"managerKey":KEY,"action":"lock"}),{"locked":True})
        with self.assertRaises(bridge.APIError) as lock:bridge.dispatch("POST","/v1/phone/start",{"documentId":ID})
        self.assertEqual(lock.exception.status,503);self.phone.path.assert_not_called()
        bridge.MAINTENANCE_UNTIL=0 # simulate a replacement process
        with self.assertRaises(bridge.APIError):bridge.ensure_not_maintaining()
        self.assertEqual(bridge.maintenance({"managerKey":KEY,"action":"unlock"}),{"locked":False})
        bridge.dispatch("POST","/v1/phone/start",{"documentId":ID})
        self.phone.path.assert_called_once()
    def test_maintenance_timeout(self):
        bridge.MAINTENANCE_UNTIL=time.monotonic()-1
        bridge.ensure_not_maintaining()
    def grant(self,scope="documents:read documents:write"):
        bridge.save_json(self.state/"oauth.json",{"scope":scope})
    def fake_voice(self,**changes):
        v={"provider":"kokoro","model":"kokoro-local","voice":"voice-a","voiceName":"A","editable":True,"override":None}
        return {**v,**changes}
    def fake_voices(self):
        return {"provider":"kokoro","model":"kokoro-local","status":"listed","data":[{"id":"voice-a","name":"A"},{"id":"voice-b","name":"B"}]}
    def test_voice_read_without_write(self):
        self.grant("documents:read")
        with patch.object(bridge,"api",side_effect=[self.fake_voice(),self.fake_voices()]) as api:
            r=bridge.dispatch("GET","/v1/voice/"+ID)
            self.assertTrue(r["needsAuthorization"]);self.assertFalse(r["editable"]);self.assertEqual(len(r["voices"]),2)
            self.assertEqual(api.call_count,2)
    def test_voice_put_is_local_and_document_scoped(self):
        self.grant()
        with patch.object(bridge,"api",side_effect=[self.fake_voice(),self.fake_voices(),{},self.fake_voice(voice="voice-b"),self.fake_voices()]) as api:
            r=bridge.dispatch("POST","/v1/voice/"+ID,{"voice":"voice-b","expectedOverride":None})
            self.assertEqual(r["voice"],"voice-b")
            api.assert_any_call("/documents/"+ID+"/playback/voice",{"selection":{"provider":"kokoro","model":"kokoro-local","voice":"voice-b"},"expectedOverride":None},method="PUT")
            self.assertIsNone(self.phone.text_cache)
    def test_voice_rejects_stale_unlisted_unauthorized_and_active(self):
        self.grant()
        self.phone.session={"doc":ID}
        with patch.object(bridge,"api") as api, self.assertRaises(bridge.APIError) as active:
            bridge.change_voice(ID,{"voice":"voice-b","expectedOverride":None})
        self.assertEqual(active.exception.data["error"]["code"],"PHONE_SESSION_ACTIVE");api.assert_not_called()
        self.phone.session=None
        for body,voice,scope,code in [
            ({"voice":"voice-b","expectedOverride":None},self.fake_voice(override={"voice":"other"}),"documents:write","VOICE_OVERRIDE_CHANGED"),
            ({"voice":"voice-other","expectedOverride":None},self.fake_voice(),"documents:write",None),
            ({"voice":"voice-b","expectedOverride":None},self.fake_voice(),"documents:read","VOICE_AUTH_REQUIRED")
        ]:
            self.grant(scope)
            with patch.object(bridge,"api",side_effect=[voice,self.fake_voices()]) as api,self.assertRaises(bridge.APIError) as err:
                bridge.change_voice(ID,body)
            self.assertEqual(api.call_count,2)
            if code:self.assertEqual(err.exception.data["error"]["code"],code)
        with patch.object(bridge,"api",return_value=self.fake_voice(provider="cloud")) as api,self.assertRaises(bridge.APIError):
            bridge.voice_details(ID)
        self.assertEqual(api.call_count,1)
    def test_authorization_status_no_credentials(self):
        required=bridge.SCOPES.split()
        result=bridge.authorization_status()
        self.assertEqual(result["status"],"missing")
        self.assertEqual(result["missingScopes"],required)
        grant={"access_token":"secret-test-token","refresh_token":"secret-test-refresh"}
        bridge.save_json(self.state/"oauth.json",grant)
        old=bridge.dispatch("GET","/v1/bridge/authorization")
        self.assertEqual(old["status"],"upgrade_required");self.assertEqual(old["missingScopes"],["documents:write"])
        self.assertTrue(old["playbackAuthorized"])
        grant["scope"]=bridge.SCOPES;bridge.save_json(self.state/"oauth.json",grant)
        ready=bridge.authorization_status();self.assertEqual(ready["status"],"ready");self.assertEqual(ready["missingScopes"],[])
        self.assertNotIn("secret-test",str(ready))
        grant["scope"]="documents:read";bridge.save_json(self.state/"oauth.json",grant)
        self.assertFalse(bridge.authorization_status()["playbackAuthorized"])
        grant.pop("refresh_token");grant["expires_at"]=time.time()-1;bridge.save_json(self.state/"oauth.json",grant)
        self.assertEqual(bridge.authorization_status()["status"],"missing")
    def test_authenticated_manager_endpoints(self):
        self.status()
        server=bridge.http.server.ThreadingHTTPServer(("127.0.0.1",0),bridge.Handler)
        t=threading.Thread(target=server.serve_forever,daemon=True);t.start()
        url="http://127.0.0.1:"+str(server.server_port)+"/v1/bridge/update"
        try:
            with self.assertRaises(urllib.error.HTTPError) as e:urllib.request.urlopen(url,timeout=3)
            self.assertEqual(e.exception.code,401)
            request=urllib.request.Request(url,headers={"Authorization":"Bearer "+bridge.key()})
            with urllib.request.urlopen(request,timeout=3) as r:self.assertTrue(json.load(r)["managed"])
        finally:server.shutdown();server.server_close();t.join()

if __name__=="__main__":unittest.main()
