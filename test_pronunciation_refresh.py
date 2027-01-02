import base64, hashlib, json, tempfile, threading, unittest
from pathlib import Path
from unittest.mock import Mock
import bridge
from phone_stream import PhoneStream, PronunciationRefresh, REFRESH_REVISION, REFRESH_REVISION_V2, render_scope, BackgroundBook

DOC="a"*64
OWNER="b"*64
IDENTITY="c"*64
TEXT="Zorva'nel arrived."
KEY="segment-1"
raw=(bytes.fromhex("fffb90c4")+b"x"*413)*10
duration=round(10*1152000/44100)

def fixture():
    return {"revision":REFRESH_REVISION,"identity":IDENTITY,"ordinal":1,"segmentKey":KEY,
        "textHash":hashlib.sha256(TEXT.encode()).hexdigest(),"audioHash":hashlib.sha256(raw).hexdigest(),
        "audio":base64.b64encode(raw).decode(),"durationMs":duration,"alignment":{"sentence":TEXT,"sentenceIndex":1,
        "words":[{"charStart":0,"charEnd":10,"startSec":0.04,"endSec":0.22}]}}

class RefreshTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.owner=OWNER
        self.phone=PhoneStream(Mock(),bridge.APIError,bridge.doc_id,Mock(),Mock(),Mock(),Path(self.temp.name))
        self.keys={0:"zero",1:KEY};self.texts={0:"Normal sentence.",1:TEXT};self.voice={"provider":"kokoro","voice":"am_michael"}
        self.phone.plan=Mock(return_value=({"planId":"p","planSignature":"s","pronunciationRefreshIdentity":IDENTITY,"segments":[{"ordinal":n,"text":t} for n,t in self.texts.items()]},self.keys,self.voice))
        self.api=Mock(side_effect=self.upstream)
        self.refresh=PronunciationRefresh(self.phone,self.api,bridge.APIError,Path(self.temp.name),lambda:self.owner,threading.RLock(),lambda:None)
        self.phone.refresh_cache=self.refresh
        self.renders=0
        self.bad=False
    def tearDown(self):self.temp.cleanup()
    def upstream(self,path,body):
        if body["action"]=="preview":return {"revision":REFRESH_REVISION,"identity":IDENTITY,"ordinals":[1],"count":2,"nextOffset":None}
        self.renders+=1
        response=fixture()
        if self.bad:response["audioHash"]="0"*64
        return response
    def preview(self):return self.refresh.preview({"documentId":DOC,"offset":0})
    def test_compact_cache_path_isolates_owner_document_and_scope(self):
        # Add a deliberately deep root so a legacy three-hash directory
        # cannot fit the Windows path limit. Include temporary suffix budget.
        self.refresh.state=Path(self.temp.name)/("x"*65)
        scope="b"*64
        path=self.refresh.path(DOC,scope,1,OWNER)
        self.assertEqual(len(path.parent.name),64)
        self.assertLess(len(str(path))+21,len(str(self.refresh.state))+150)
        for doc,sc,owner in [("f"*64,scope,OWNER),(DOC,"c"*64,OWNER),(DOC,scope,"d"*64)]:
            self.assertNotEqual(path,self.refresh.path(doc,sc,1,owner))
        p=self.preview();r=self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertEqual(r["audioHash"],fixture()["audioHash"])
        self.assertTrue(self.refresh.path(DOC,p["renderScope"],1).is_file())
        self.assertEqual(self.refresh.render({"token":p["token"],"ordinal":1}),r)
        self.assertEqual(self.renders,1)
    def test_storage_write_failure_is_retryable(self):
        p=self.preview()
        self.refresh.state=Path(self.temp.name)/"blocked"
        self.refresh.state.write_text("not a directory")
        with self.assertRaises(bridge.APIError) as err:self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertEqual(err.exception.status,507)
        self.refresh.state=Path(self.temp.name)/"retry"
        self.assertEqual(self.refresh.render({"token":p["token"],"ordinal":1})["audioHash"],fixture()["audioHash"])
    def test_selective_cache_keeps_original_and_reuses_correction(self):
        p=self.preview();self.assertEqual(p["ordinals"],[1])
        self.assertEqual(p["renderScope"],render_scope(DOC,self.keys,self.texts,self.voice))
        with self.assertRaises(bridge.APIError):self.refresh.render({"token":p["token"],"ordinal":0})
        r=self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertEqual(base64.b64decode(r["audio"]),raw)
        self.assertEqual(self.renders,1)
        self.assertEqual(self.refresh.render({"token":p["token"],"ordinal":1}),r)
        self.assertEqual(self.renders,1)
        no_audio=self.refresh.render({"token":p["token"],"ordinal":1,"includeAudio":False});self.assertNotIn("audio",no_audio);self.assertEqual(no_audio["audioHash"],r["audioHash"]);self.assertEqual(self.renders,1)
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],0,"zero",self.texts[0],IDENTITY))
        self.assertEqual(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,IDENTITY)[0],raw)
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,"different",TEXT,IDENTITY))
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,"Different",IDENTITY))
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,"f"*64))
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,None))
        self.owner="d"*64
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,IDENTITY))
        with self.assertRaises(bridge.APIError):self.refresh.render({"token":p["token"],"ordinal":1})
    def test_corrupt_correction_rejected_and_retry(self):
        p=self.preview();self.bad=True
        with self.assertRaises(bridge.APIError):self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,IDENTITY))
        self.bad=False;self.refresh.render({"token":p["token"],"ordinal":1})
        path=self.refresh.path(DOC,p["renderScope"],1)
        path.write_text("{}")
        self.assertIsNone(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,IDENTITY))
        self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertEqual(self.refresh.overlay(DOC,p["renderScope"],1,KEY,TEXT,IDENTITY)[0],raw)
    def test_normal_phone_and_background_paths_use_correction(self):
        p=self.preview();self.refresh.render({"token":p["token"],"ordinal":1})
        self.phone.session={"token":"a"*32,"doc":DOC,"scope":p["renderScope"],"refreshIdentity":IDENTITY,"keys":self.keys,"texts":self.texts,"start":0,"ordinal":1}
        self.phone.cursor=Mock()
        self.assertEqual(self.phone.segment_audio("a"*32,1,True,True)[0],raw)
        bg=BackgroundBook(self.phone,Mock(),bridge.APIError,Mock(),Mock())
        bg.current=Mock(return_value={"doc":DOC,"scope":p["renderScope"],"refreshIdentity":IDENTITY,"keys":self.keys,"texts":self.texts,"groups":{}})
        self.assertEqual(bg._segment("fake",1)[0],raw)
    def test_v2_refresh_keeps_old_cache_until_new_record_verified(self):
        old=self.preview();self.refresh.render({"token":old["token"],"ordinal":1})
        scope=old["renderScope"]
        old_path=self.refresh.path(DOC,scope,1)
        old_bytes=old_path.read_bytes()
        new_raw=(bytes.fromhex("fffb90c4")+b"y"*413)*10
        new_hash=hashlib.sha256(new_raw).hexdigest()
        def upstream(path,body):
            if body["action"]=="preview":return {"revision":REFRESH_REVISION_V2,"identity":IDENTITY,"ordinals":[1],"count":2,"nextOffset":None}
            self.renders+=1
            r=fixture()
            if self.bad:return r # stale v1 response must fail
            return {**r,"revision":REFRESH_REVISION_V2,"audio":base64.b64encode(new_raw).decode(),"audioHash":new_hash}
        self.refresh.api=Mock(side_effect=upstream)
        p=self.preview();self.assertEqual(p["revision"],REFRESH_REVISION_V2)
        self.assertEqual(self.refresh.overlay(DOC,scope,1,KEY,TEXT,IDENTITY)[0],raw)
        self.bad=True
        with self.assertRaises(bridge.APIError):self.refresh.render({"token":p["token"],"ordinal":1})
        self.assertEqual(self.refresh.overlay(DOC,scope,1,KEY,TEXT,IDENTITY)[0],raw)
        self.assertIsNone(self.refresh.read(DOC,scope,1,KEY,TEXT,IDENTITY,revision=REFRESH_REVISION_V2))
        self.bad=False
        result=self.refresh.render({"token":p["token"],"ordinal":1});self.assertEqual(result["revision"],REFRESH_REVISION_V2)
        self.assertEqual(result["audioHash"],new_hash)
        self.assertEqual(old_path.read_bytes(),old_bytes)
        self.assertEqual(self.refresh.overlay(DOC,scope,1,KEY,TEXT,IDENTITY)[0],new_raw)
        self.assertEqual(self.renders,3)
        self.assertEqual(self.refresh.render({"token":p["token"],"ordinal":1}),result)
        self.assertEqual(self.renders,3)
        self.assertIsNone(self.refresh.overlay(DOC,scope,1,KEY,TEXT,"f"*64))
        self.assertIsNotNone(self.refresh.read(DOC,scope,1,KEY,TEXT,IDENTITY))
        self.assertIsNotNone(self.refresh.read(DOC,scope,1,KEY,TEXT,IDENTITY,revision=REFRESH_REVISION_V2))

    def test_mixed_preview_revisions_rejected(self):
        self.refresh.api=Mock(side_effect=[
            {"revision":REFRESH_REVISION_V2,"identity":IDENTITY,"ordinals":[],"count":2,"nextOffset":1},
            {"revision":REFRESH_REVISION,"identity":IDENTITY,"ordinals":[1],"count":2,"nextOffset":None},
        ])
        p=self.preview()
        with self.assertRaises(bridge.APIError) as caught:self.refresh.preview({"documentId":DOC,"offset":1,"token":p["token"]})
        self.assertEqual(caught.exception.status,409)
        self.assertFalse(self.refresh.job["done"])
    def test_no_unsupported_version_writes(self):
        self.refresh.api=Mock(side_effect=bridge.APIError(404,{}))
        with self.assertRaises(bridge.APIError) as err:self.preview()
        self.assertEqual(err.exception.status,409)
        self.assertEqual(list(Path(self.temp.name).glob("**/*.json")),[])
