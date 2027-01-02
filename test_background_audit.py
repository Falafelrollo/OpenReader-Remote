"""Synthetic regression tests for leased background downloads and stalled exports.

No live PC, files, books, or upstream calls are used.
"""
import contextlib, tempfile, threading, time, unittest
from pathlib import Path
from unittest.mock import Mock, patch
import bridge
from phone_stream import BackgroundBook, render_scope

ID="a"*64
OTHER="b"*64
KEY="k"*43

class Clock:
    def __init__(self):self.now=1000
    def __call__(self):return self.now
    def advance(self,seconds):self.now+=seconds

class Fixture:
    def __init__(self):
        self.clock=Clock()
        self.keys={n:str(n) for n in range(10)}
        self.texts={n:"Synthetic "+str(n) for n in self.keys}
        self.voice={"provider":"kokoro","voice":"voice-a","model":"kokoro"}
        self.plan={"planId":"p","planSignature":"sig","segments":[{"ordinal":n,"segmentKey":self.keys[n],"text":self.texts[n]} for n in self.keys]}
        self.phone=Mock(lock=threading.RLock(),session=None,closing=0)
        self.phone.plan.return_value=(self.plan,self.keys,self.voice)
        self.phone.ordinal.side_effect=lambda n:n
        self.whole_status="generating";self.generation_state=None;self.whole_segments=True
        self.rendered=0;self.whole_progress=0;self.skip=0
        self.artifact_status="building";self.artifact_state=None;self.artifact_retry=None;self.artifact_progress=0;self.artifact_url=None
        self.calls=[]
        self.reader=Mock(side_effect=self.read_session)
        self.opener=Mock()
        self.bg=BackgroundBook(self.phone,self.api,bridge.APIError,self.reader,self.opener,
            gate=bridge.MAINTENANCE_LOCK,ensure_available=bridge.ensure_not_maintaining,clock=self.clock)
    def scope(self,ident=ID):return render_scope(ident,self.keys,self.texts,self.voice)
    def read_session(self,*args):
        # Actual bridge helper also enters MAINTENANCE_LOCK under the job lock.
        with bridge.MAINTENANCE_LOCK:
            bridge.ensure_not_maintaining()
            return "tts-live-"+"c"*48
    def api(self,path,obj=None):
        self.calls.append((path,obj))
        if path.endswith("/audiobooks") and obj is not None:
            return {"id":"whole"} if obj.get("chapter") is None else self.artifact()
        if path.endswith("/audiobooks/whole"):
            result={"status":self.whole_status,"progress":self.whole_progress,"segments":None}
            if self.generation_state is not None:result["generation"]={"state":self.generation_state}
            if self.whole_segments:
                result["segments"]={"plannedSegments":10,"completedSegments":self.rendered,
                    "chapters":[{"index":0,"plannedSegments":10,"completedSegments":self.rendered,"skippedSegments":self.skip}]}
            return result
        if path.endswith("/audiobooks/chapter"):return self.artifact()
        raise AssertionError(path)
    def artifact(self):
        result={"id":"chapter","status":self.artifact_status,"progress":self.artifact_progress,"downloadUrl":self.artifact_url}
        if self.artifact_state is not None:result["artifact"]={"state":self.artifact_state}
        if self.artifact_retry is not None:result["retryAfterMs"]=self.artifact_retry
        return result

class BackgroundAuditTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.stack=contextlib.ExitStack()
        self.stack.enter_context(patch.object(bridge,"STATE",Path(self.tmp.name)))
        self.stack.enter_context(patch.object(bridge,"MAINTENANCE_UNTIL",0.0))
        self.f=Fixture()
        self.stack.enter_context(patch.object(bridge,"PHONE",self.f.phone))
        self.stack.enter_context(patch.object(bridge,"BACKGROUND",self.f.bg))
        bridge.save_json(bridge.manager_dir()/"manager.json",{"key":KEY})
    def tearDown(self):
        self.stack.close();self.tmp.cleanup()
    def start(self,ident=ID):
        return bridge.dispatch("POST","/v1/phone/background-start",{"documentId":ident,"renderScope":self.f.scope(ident)})["token"]
    def ready(self,token):
        return bridge.dispatch("POST","/v1/phone/background-ready",{"token":token,"ordinal":0})
    def lock(self):return bridge.maintenance({"managerKey":KEY,"action":"lock"})
    def unlock(self):return bridge.maintenance({"managerKey":KEY,"action":"unlock"})
    def assert_busy(self):
        with self.assertRaises(bridge.APIError) as err:self.lock()
        self.assertEqual(err.exception.status,409)
        self.assertEqual(err.exception.data["error"]["code"],"BACKGROUND_TRANSFER_ACTIVE")
    def test_idle_lease_blocks_maintenance_and_same_book_voice_but_not_other(self):
        t=self.start()
        self.assert_busy()
        self.assertTrue(self.f.bg.busy(ID));self.assertFalse(self.f.bg.busy(OTHER))
        details={"needsAuthorization":False,"editable":True,"override":None,"voices":[{"id":"voice-a"}],"voice":"voice-a","model":"kokoro"}
        with patch.object(bridge,"voice_details",return_value=details) as catalog:
            with self.assertRaises(bridge.APIError) as err:
                bridge.change_voice(ID,{"voice":"voice-a","expectedOverride":None})
            self.assertEqual(err.exception.data["error"]["code"],"BACKGROUND_TRANSFER_ACTIVE")
            catalog.assert_not_called()
            self.assertEqual(bridge.change_voice(OTHER,{"voice":"voice-a","expectedOverride":None}),details)
        bridge.dispatch("POST","/v1/phone/background-stop",{"token":t})
        self.assertFalse(self.f.bg.busy());self.assertEqual(self.lock(),{"locked":True})
        self.assertFalse(any("/cancel" in path for path,_ in self.f.calls))
    def test_other_background_start_cannot_displace_active_lease(self):
        token=self.start()
        self.assertEqual(self.start(),token)
        with self.assertRaises(bridge.APIError) as err:self.start(OTHER)
        self.assertEqual(err.exception.status,423)
        with self.assertRaises(bridge.APIError) as err:
            bridge.dispatch("POST","/v1/phone/background-start",{"documentId":ID,"renderScope":"d"*64})
        self.assertEqual(err.exception.status,423)
        self.assertFalse(self.ready(token)["ready"])
        # A dead phone releases its lease without cancelling the upstream render.
        self.f.clock.advance(121)
        other=self.start(OTHER);self.assertNotEqual(other,token)
        self.assertEqual(self.f.bg.job["doc"],OTHER)
        self.assertFalse(any("/cancel" in path for path,_ in self.f.calls))
    def test_expired_transfer_never_resurrects_and_can_reattach(self):
        old=self.start();old_file=Mock();self.f.bg.job["file"]=old_file
        self.f.clock.advance(121)
        self.assertFalse(self.f.bg.busy())
        self.f.bg.expire();old_file.close.assert_called_once()
        self.assertEqual(self.lock(),{"locked":True})
        with self.assertRaises(bridge.APIError) as err:self.start()
        self.assertEqual(err.exception.status,503)
        self.unlock()
        with self.assertRaises(bridge.APIError) as err:self.ready(old)
        self.assertEqual(err.exception.status,404)
        new=self.start();self.assertNotEqual(old,new)
        self.assertEqual(len([1 for path,body in self.f.calls if path.endswith("/audiobooks") and body.get("chapter") is None]),2)
        self.assertFalse(any("/cancel" in path for path,_ in self.f.calls))
    def test_background_start_reserves_before_job_lock_and_reentry(self):
        entered=threading.Event();release=threading.Event();results=[];errors=[]
        def plan(_):
            entered.set()
            if not release.wait(4):raise AssertionError("start was blocked by maintenance")
            return self.f.plan,self.f.keys,self.f.voice
        self.f.phone.plan.side_effect=plan
        def start():
            try:results.append(self.start())
            except Exception as e:errors.append(e)
        worker=threading.Thread(target=start);worker.start()
        try:
            self.assertTrue(entered.wait(2))
            self.assert_busy() # must not wait for BackgroundBook.lock
            with self.assertRaises(bridge.APIError) as err:
                bridge.change_voice(ID,{"voice":"voice-a","expectedOverride":None})
            self.assertEqual(err.exception.data["error"]["code"],"BACKGROUND_TRANSFER_ACTIVE")
        finally:release.set();worker.join(5)
        self.assertFalse(worker.is_alive());self.assertEqual(errors,[]);self.assertEqual(len(results),1)
    def test_long_inflight_ready_and_relay_protected_even_after_lease_age(self):
        t=self.start();entered=threading.Event();release=threading.Event();errors=[]
        old_api=self.f.bg.api
        def api(path,obj=None):
            entered.set()
            if not release.wait(4):raise AssertionError("ready was blocked by maintenance")
            return old_api(path,obj)
        self.f.bg.api=api
        def background_ready():
            try:self.ready(t)
            except Exception as e:errors.append(e)
        worker=threading.Thread(target=background_ready);worker.start()
        try:
            self.assertTrue(entered.wait(2));self.f.clock.advance(150);self.assert_busy()
        finally:release.set();worker.join(5)
        self.assertEqual(errors,[]);self.assertFalse(worker.is_alive())
        self.f.bg.api=old_api
        # The HTTP relay is still active after the local file read returns.
        self.f.bg._segment=Mock(return_value=(b"audio",None,self.f.scope(),None))
        entered.clear();release.clear()
        handler=Mock();handler.connection.gettimeout.return_value=None
        def write(_):
            entered.set()
            if not release.wait(4):raise AssertionError("relay was blocked by maintenance")
        handler.wfile.write.side_effect=write
        thread=threading.Thread(target=self.f.bg.relay,args=(handler,t,0));thread.start()
        try:
            self.assertTrue(entered.wait(2));self.f.clock.advance(150);self.assert_busy()
        finally:release.set();thread.join(5)
        self.assertFalse(thread.is_alive())
        handler.connection.settimeout.assert_any_call(30)
        handler.connection.settimeout.assert_any_call(None)
        self.f.clock.advance(121);self.assertFalse(self.f.bg.busy());self.assertEqual(self.lock(),{"locked":True})
    def test_terminal_whole_ready_without_plan_or_incomplete_fails_and_releases(self):
        for segments,completed in ((False,0),(True,9)):
            self.f.whole_status="ready";self.f.whole_segments=segments;self.f.rendered=completed
            token=self.start()
            with self.assertRaises(bridge.APIError) as err:self.ready(token)
            self.assertEqual(err.exception.status,409);self.assertIn("completed",str(err.exception.data))
            self.assertFalse(self.f.bg.busy())
    def test_nested_terminal_generation_and_artifact_states_fail(self):
        self.f.generation_state="failed"
        t=self.start()
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertEqual(err.exception.status,409);self.assertFalse(self.f.bg.busy())
        self.f.generation_state="complete";self.f.rendered=10
        for state in ("failed","stale"):
            self.f.artifact_status="building";self.f.artifact_state=state
            t=self.start()
            with self.assertRaises(bridge.APIError) as err:self.ready(t)
            self.assertEqual(err.exception.status,409);self.assertFalse(self.f.bg.busy())
        self.f.artifact_status="ready";self.f.artifact_state="ready";self.f.artifact_url=""
        t=self.start()
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertEqual(err.exception.status,502);self.assertFalse(self.f.bg.busy())
    def test_whole_watchdog_does_not_reset_on_oscillation(self):
        t=self.start()
        self.assertFalse(self.ready(t)["ready"])
        for i in range(1,21):
            self.f.clock.advance(60)
            self.f.whole_status="queued" if i%2 else "generating"
            self.assertEqual(self.ready(t)["queued"],i%2==1)
        # One finite phase transition can renew the progress clock, but
        # subsequent requeues only park it, never discard active elapsed time.
        self.f.clock.advance(60);self.f.whole_status="queued"
        self.assertTrue(self.ready(t)["queued"])
        self.f.clock.advance(60);self.f.whole_status="generating"
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertIn("no progress",str(err.exception.data));self.assertFalse(self.f.bg.busy())
    def test_whole_queue_can_wait_hours_then_render(self):
        for has_plan in (False,True):
            self.f.whole_segments=has_plan;self.f.rendered=0
            self.f.whole_status="queued";self.f.generation_state="queued"
            t=self.start()
            for _ in range(181):
                r=self.ready(t)
                self.assertTrue(r["queued"]);self.assertFalse(r["ready"])
                self.f.clock.advance(60)
            self.f.whole_status="generating";self.f.generation_state="generating"
            self.assertFalse(self.ready(t)["queued"])
            for _ in range(9):
                self.f.clock.advance(60);self.assertFalse(self.ready(t)["ready"])
            self.f.clock.advance(60)
            with self.assertRaises(bridge.APIError) as err:self.ready(t)
            self.assertIn("10 minutes",str(err.exception.data));self.assertFalse(self.f.bg.busy())
    def test_queued_export_can_wait_hours_and_finish(self):
        self.f.whole_status="complete";self.f.rendered=10
        self.f.artifact_status="waiting";self.f.artifact_state="waiting";self.f.artifact_retry=5000
        t=self.start()
        for _ in range(181):
            self.assertTrue(self.ready(t)["queued"]);self.f.clock.advance(60)
        self.f.artifact_status="building";self.f.artifact_state="building"
        self.assertFalse(self.ready(t)["queued"])
        for _ in range(14):
            self.f.clock.advance(60);self.assertFalse(self.ready(t)["ready"])
        self.f.artifact_status="ready";self.f.artifact_state="ready";self.f.artifact_url="/valid"
        self.assertTrue(self.ready(t)["ready"])
    def test_ambiguous_building_and_wait_without_retry_are_not_exempt(self):
        for state,status,retry in (("building","queued",5000),("waiting","waiting",None)):
            self.f.rendered=10;self.f.whole_status="complete"
            self.f.artifact_status=status;self.f.artifact_state=state;self.f.artifact_retry=retry
            t=self.start()
            for _ in range(15):
                self.assertFalse(self.ready(t)["queued"]);self.f.clock.advance(60)
            with self.assertRaises(bridge.APIError) as err:self.ready(t)
            self.assertIn("15 minutes",str(err.exception.data))
    def test_explicit_active_state_overrides_queued_summary(self):
        self.f.whole_status="queued";self.f.generation_state="generating"
        t=self.start()
        self.assertFalse(self.ready(t)["queued"])
        for _ in range(9):
            self.f.clock.advance(60);self.assertFalse(self.ready(t)["ready"])
        self.f.clock.advance(60)
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertIn("10 minutes",str(err.exception.data))
    def test_queued_job_still_fails_on_terminal_error(self):
        self.f.whole_status="queued";self.f.generation_state="queued"
        t=self.start();self.assertTrue(self.ready(t)["queued"])
        self.f.generation_state="failed"
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertEqual(err.exception.status,409);self.assertFalse(self.f.bg.busy())
    def test_advancing_whole_render_survives_more_than_watchdog_duration(self):
        t=self.start()
        for i in range(26):
            if i and i%5==0:self.f.rendered+=1
            self.assertFalse(self.ready(t)["ready"]);self.f.clock.advance(60)
        self.f.rendered=10;self.f.whole_status="ready"
        self.f.artifact_status="ready";self.f.artifact_url="/valid"
        self.assertTrue(self.ready(t)["ready"])
    def test_chapter_export_watchdog_and_progress(self):
        self.f.rendered=10;self.f.whole_status="complete"
        t=self.start()
        self.assertFalse(self.ready(t)["ready"])
        for _ in range(14):
            self.f.clock.advance(60);self.assertFalse(self.ready(t)["ready"])
        self.f.clock.advance(60)
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertIn("15 minutes",str(err.exception.data));self.assertFalse(self.f.bg.busy())
        t=self.start()
        for i in range(26):
            if i and i%5==0:self.f.artifact_progress+=.1
            self.assertFalse(self.ready(t)["ready"]);self.f.clock.advance(60)
        self.f.artifact_status="ready";self.f.artifact_url="/valid"
        self.assertTrue(self.ready(t)["ready"])
    def test_lost_upstream_job_clears_lease(self):
        t=self.start()
        self.f.bg.api=Mock(side_effect=bridge.APIError(404,{"error":"missing job"}))
        with self.assertRaises(bridge.APIError) as err:self.ready(t)
        self.assertEqual(err.exception.status,404);self.assertFalse(self.f.bg.busy())

if __name__=="__main__":unittest.main()
