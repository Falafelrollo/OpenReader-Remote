"""Isolated bridge manager/voice contract regression tests, no live PC or book access."""
import json, os, tempfile, time, threading, unittest, urllib.request, urllib.error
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
        missing=bridge.dispatch("GET","/v1/bridge/update")
        self.assertTrue(missing["statusKnown"]);self.assertFalse(missing["managed"]);self.assertFalse(missing["managerOnline"])
        self.status()
        result=bridge.dispatch("GET","/v1/bridge/update")
        self.assertTrue(result["statusKnown"]);self.assertTrue(result["managed"]);self.assertEqual(result["availableVersion"],NEXT_VERSION)
        self.assertNotIn("private hidden",str(result))
        self.status(updated=time.time()-60);stale=bridge.manager_status()
        self.assertTrue(stale["statusKnown"]);self.assertTrue(stale["managed"]);self.assertFalse(stale["managerOnline"]);self.assertIsNone(stale["availableVersion"])
        self.status(managed=False);self.assertFalse(bridge.manager_status()["managed"])
        self.status(version="1.0");self.assertFalse(bridge.manager_status()["managed"])
        self.status(updated="invalid");malformed=bridge.manager_status()
        self.assertFalse(malformed["statusKnown"]);self.assertIsNone(malformed["availableVersion"])
        health=bridge.dispatch("GET","/v1/bridge/health")
        self.assertEqual(health,{"ok":True,"version":bridge.BRIDGE_VERSION,"bridgeId":bridge.bridge_identity()})
        bridge.save_json(self.state/"pairing.json",{"key":"x"*43})
        self.assertEqual(bridge.bridge_identity(),health["bridgeId"])
    def test_fresh_manager_record_with_missing_or_unknown_state_is_not_authoritative(self):
        path=bridge.manager_dir()/"status.json"
        for state in (None,"future-state",[],{}):
            with self.subTest(state=state),patch.object(bridge.time,"sleep"):
                self.status(state=state)
                if state is None:
                    raw=bridge.read_json(path);raw.pop("state");bridge.save_json(path,raw)
                result=bridge.manager_status()
                self.assertFalse(result["statusKnown"]);self.assertFalse(result["managed"]);self.assertIsNone(result["availableVersion"])
                with self.assertRaises(bridge.APIError) as denied:bridge.manager_request({"action":"check"})
                self.assertEqual(denied.exception.status,409)
                self.assertFalse((bridge.manager_dir()/"request.json").exists())
        self.status(updated=float("nan"))
        with patch.object(bridge.time,"sleep"):
            self.assertFalse(bridge.manager_status()["statusKnown"])

    def test_nonfinite_pending_timestamp_is_unknown(self):
        self.status()
        path=bridge.manager_dir()/"request.json"
        for value in (float("nan"),float("inf"),float("-inf"),10**400):
            with self.subTest(value=value),patch.object(bridge.time,"sleep"):
                bridge.save_json(path,{"id":"a"*32,"created":value,"action":"check","version":None})
                before=path.read_bytes()
                self.assertIsNone(bridge.manager_status()["requestPending"])
                with self.assertRaises(bridge.APIError) as denied:bridge.manager_request({"action":"check"})
                self.assertEqual(denied.exception.status,409);self.assertEqual(path.read_bytes(),before)

    def test_manager_status_recovers_transient_reads_and_never_uses_stale_status(self):
        self.status()
        path=bridge.manager_dir()/"status.json"
        original=bridge.read_manager_text_once
        errors=[PermissionError("sharing violation"),FileNotFoundError("replacement gap"),TimeoutError("temporary"),ValueError("temporary JSON")]
        def flaky(candidate):
            if candidate==path and errors:raise errors.pop(0)
            return original(candidate)
        with patch.object(bridge,"read_manager_text_once",side_effect=flaky),patch.object(bridge.time,"sleep") as pause:
            r=bridge.manager_status()
            self.assertTrue(r["statusKnown"]);self.assertTrue(r["managed"]);self.assertEqual(r["availableVersion"],NEXT_VERSION)
            self.assertFalse(errors)
            self.assertLessEqual(sum(call.args[0] for call in pause.call_args_list),0.61)
        def unavailable(candidate):
            if candidate==path:raise PermissionError("locked")
            return original(candidate)
        with patch.object(bridge,"read_manager_text_once",side_effect=unavailable),patch.object(bridge.time,"sleep"):
            r=bridge.manager_status()
            self.assertFalse(r["statusKnown"]);self.assertFalse(r["managed"]);self.assertFalse(r["managerOnline"]);self.assertIsNone(r["availableVersion"])
            with self.assertRaises(bridge.APIError) as error:bridge.manager_request({"action":"install","version":NEXT_VERSION})
            self.assertEqual(error.exception.status,409)
            self.assertFalse((bridge.manager_dir()/"request.json").exists())
        path.write_text("{half",encoding="utf-8")
        with patch.object(bridge.time,"sleep"):
            self.assertFalse(bridge.manager_status()["statusKnown"])

    def test_pending_read_failures_never_overwrite_an_unconfirmed_request(self):
        self.status()
        request=bridge.manager_dir()/"request.json"
        handled=bridge.manager_dir()/"last-request.txt"
        bridge.save_json(request,{"id":"a"*32,"created":time.time(),"action":"check","version":None})
        before=request.read_bytes()
        original=bridge.read_manager_text_once
        for path in (request,handled):
            def unavailable(candidate):
                if candidate==path:raise PermissionError("locked")
                return original(candidate)
            with patch.object(bridge,"read_manager_text_once",side_effect=unavailable),patch.object(bridge.time,"sleep"):
                self.assertIsNone(bridge.manager_status()["requestPending"])
                with self.assertRaises(bridge.APIError) as error:bridge.manager_request({"action":"check"})
                self.assertEqual(error.exception.status,409)
                self.assertEqual(request.read_bytes(),before)
        self.assertTrue(bridge.manager_status()["requestPending"])
        handled.write_text("a"*32,encoding="utf-8")
        self.assertFalse(bridge.manager_status()["requestPending"])
        self.assertEqual(bridge.manager_request({"action":"check"})["state"],"checking")

    def test_managed_maintenance_missing_race_at_fresh_process(self):
        # A truly standalone bridge has no manager directory and can proceed
        # without sleeping; the manager's own installation marker changes this.
        with patch.object(bridge.time,"sleep") as pause:
            bridge.ensure_not_maintaining();pause.assert_not_called()
        bridge.save_json(bridge.manager_dir()/"manager.json",{"key":KEY})
        for _ in range(3):
            with patch.object(bridge.time,"sleep") as pause:
                bridge.ensure_not_maintaining()
                self.assertGreater(sum(c.args[0] for c in pause.call_args_list),0)
                self.assertLessEqual(sum(c.args[0] for c in pause.call_args_list),0.03)
        bridge.save_json(bridge.manager_dir()/"maintenance.json",{"until":time.time()+30})
        original=bridge.read_manager_text_once
        misses=[FileNotFoundError("replacement gap"),FileNotFoundError("replacement still underway")]
        def race(path):
            if path.name=="maintenance.json" and misses:raise misses.pop(0)
            return original(path)
        self.assertEqual(bridge.MAINTENANCE_UNTIL,0) # simulated fresh process
        with patch.object(bridge,"read_manager_text_once",side_effect=race),patch.object(bridge.time,"sleep"):
            with self.assertRaises(bridge.APIError) as blocked:bridge.ensure_not_maintaining()
        self.assertEqual(blocked.exception.status,503);self.assertFalse(misses)

    def test_persisted_nonfinite_maintenance_timestamp_fails_closed_after_restart(self):
        self.assertEqual(bridge.MAINTENANCE_UNTIL,0) # fresh process, persisted file is authoritative
        path=bridge.manager_dir()/"maintenance.json"
        for until in (float("nan"),float("inf"),float("-inf"),10**400):
            with self.subTest(until=until):
                bridge.save_json(path,{"until":until})
                with self.assertRaises(bridge.APIError) as blocked:bridge.ensure_not_maintaining()
                self.assertEqual(blocked.exception.status,503)
        bridge.save_json(path,{"until":time.time()-1});bridge.ensure_not_maintaining()
        bridge.save_json(path,{"until":0});bridge.ensure_not_maintaining()

    def test_unreadable_manager_key_and_maintenance_fail_closed(self):
        bridge.save_json(bridge.manager_dir()/"manager.json",{"key":KEY})
        bridge.save_json(bridge.manager_dir()/"maintenance.json",{"until":time.time()+30})
        original=bridge.read_manager_text_once
        def unavailable(candidate):
            if candidate.name in ("manager.json","maintenance.json"):raise PermissionError("locked")
            return original(candidate)
        with patch.object(bridge,"read_manager_text_once",side_effect=unavailable),patch.object(bridge.time,"sleep"):
            with self.assertRaises(bridge.APIError) as denied:bridge.maintenance({"managerKey":KEY,"action":"unlock"})
            self.assertEqual(denied.exception.status,403)
            with self.assertRaises(bridge.APIError) as blocked:bridge.ensure_not_maintaining()
            self.assertEqual(blocked.exception.status,503)
        self.assertGreater(bridge.read_json(bridge.manager_dir()/"maintenance.json")["until"],time.time())

    @unittest.skipUnless(os.name=="nt","Windows file sharing semantics")
    def test_actual_windows_manager_replace_and_retry(self):
        import ctypes
        from ctypes import wintypes
        kernel=ctypes.WinDLL("kernel32",use_last_error=True)
        create=kernel.CreateFileW
        create.argtypes=[wintypes.LPCWSTR,wintypes.DWORD,wintypes.DWORD,wintypes.LPVOID,wintypes.DWORD,wintypes.DWORD,wintypes.HANDLE]
        create.restype=wintypes.HANDLE
        close=kernel.CloseHandle
        close.argtypes=[wintypes.HANDLE];close.restype=wintypes.BOOL
        replace=kernel.ReplaceFileW
        replace.argtypes=[wintypes.LPCWSTR,wintypes.LPCWSTR,wintypes.LPCWSTR,wintypes.DWORD,wintypes.LPVOID,wintypes.LPVOID]
        replace.restype=wintypes.BOOL
        self.status()
        p=bridge.manager_dir()/"status.json"
        temp=p.with_name("status.new")
        raw=bridge.read_json(p)
        temp.write_text(json.dumps({**raw,"state":"checking","availableVersion":None}),encoding="utf-8")
        # Same ReplaceFileW call used by .NET File.Replace. It succeeds while
        # our safe read handle is open, and old/new snapshots stay coherent.
        with bridge.open_manager_text(p) as old:
            self.assertTrue(replace(str(p),str(temp),None,0,None,None),ctypes.get_last_error())
            self.assertEqual(json.load(old)["state"],"available")
        self.assertEqual(bridge.manager_status()["state"],"checking")
        h=create(str(p),0x80000000,0,None,3,0x80,None)
        self.assertNotEqual(h,wintypes.HANDLE(-1).value)
        encountered=threading.Event();released=threading.Event();result=[];errors=[]
        original=bridge.read_manager_text_once
        def read_during_lock(candidate):
            try:return original(candidate)
            except PermissionError:
                if candidate==p:
                    encountered.set()
                    if not released.wait(3):raise AssertionError("test lock not released")
                raise
        def query():
            try:result.append(bridge.manager_status())
            except BaseException as e:errors.append(e)
        worker=threading.Thread(target=query)
        with patch.object(bridge,"read_manager_text_once",side_effect=read_during_lock):
            worker.start()
            try:
                self.assertTrue(encountered.wait(3),"did not reproduce Windows sharing conflict")
            finally:
                close(h)
                try:self.status()
                finally:released.set()
                worker.join(5)
        self.assertFalse(worker.is_alive());self.assertFalse(errors)
        self.assertTrue(result[0]["statusKnown"]);self.assertTrue(result[0]["managed"])
        self.assertEqual(result[0]["state"],"available")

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
