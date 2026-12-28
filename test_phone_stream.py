import unittest,tempfile,urllib.parse,base64,gzip,json,hashlib
from pathlib import Path
from unittest.mock import Mock
import bridge
from phone_stream import PhoneStream,signed_audio_url,exact_mp3_segment,read_mp3_segment,word_timing_header,render_scope,sentence_header,BackgroundBook
class PhoneTests(unittest.TestCase):
 def test_whole_frame_cut(self):
  frames=[bytes.fromhex("fffb90c4")+b"x"*413,bytes.fromhex("fffb92c4")+b"y"*414]*6
  data=b"".join(frames)
  self.assertEqual(exact_mp3_segment(data,round(10*1152000/44100)),b"".join(frames[:10]))
  with self.assertRaises(ValueError):exact_mp3_segment(data[:100],260)
 def test_bounded_segment_read_does_not_wait_for_pending_next(self):
  frames=[bytes.fromhex("fffb90c4")+b"x"*413,bytes.fromhex("fffb92c4")+b"y"*414]*5
  current=b"".join(frames);duration=round(10*1152000/44100);requested=round(duration*16)+2048
  self.assertGreater(requested,len(current))
  class DelayedTail:
   status=206
   def __init__(self,end):
    self.headers={"Content-Type":"audio/mpeg","Content-Range":f"bytes 0-{end}/100000"}
    self.pos=0;self.blocked=False;self.closed=False;self.reads=[]
   def __enter__(self):return self
   def __exit__(self,*args):self.closed=True
   def read(self,n):
    self.reads.append(n)
    if self.pos+n>len(current):
     self.blocked=True;raise TimeoutError("Next segment still generating")
    # Real transports may deliver shorter reads. Never consume the next frame.
    chunk=current[self.pos:self.pos+min(n,97)];self.pos+=len(chunk);return chunk
  for end in (requested-1,len(current)-1):
   response=DelayedTail(end)
   opener=Mock();opener.open.return_value=response
   api=Mock(side_effect=lambda path,obj=None:{"segments":[{"ordinal":0,"generated":True,"durationMs":duration}]} if "timeline" in path else {})
   phone=PhoneStream(api,bridge.APIError,bridge.doc_id,opener,Mock(),Mock(),Path("."))
   token="a"*32
   phone.session={"token":token,"keys":{0:"one",1:"two"},"start":0,"ordinal":0,"path":"/fake","instance":"test","url":"http://127.0.0.1:1234/audio?token=abc","sid":"test","last":0}
   self.assertEqual(phone.segment_audio(token,0),current)
   self.assertEqual(response.pos,len(current));self.assertFalse(response.blocked);self.assertTrue(response.closed)
   self.assertLess(max(response.reads),requested)
  invalid=DelayedTail(requested-1);invalid.headers["Content-Range"]="bytes 10-100/100000";opener.open.return_value=invalid
  with self.assertRaises(bridge.APIError) as err:phone.segment_audio(token,0)
  self.assertEqual(err.exception.status,502);self.assertEqual(invalid.pos,0)
 def test_frame_rates_rounding_and_short_reads(self):
  for index,rate in enumerate((44100,48000,32000)):
   for n in (1,2,10,57,123,500):
    with self.subTest(rate=rate,frames=n):
     frames=[]
     for i in range(n):
      h=0xfffb90c4 | (index<<10) | ((i%2)<<9)
      frames.append(h.to_bytes(4,"big")+b"z"*(144000*128//rate+i%2-4))
     data=b"".join(frames);ms=round(n*1152000/rate/10)*10
     self.assertEqual(exact_mp3_segment(data+b"pending next sentence",ms),data)
     with self.assertRaises(ValueError):exact_mp3_segment(data[:-1],ms)
  for bad in (b"\x00"*10,bytes.fromhex("fffb80c4")+b"x"*500,bytes.fromhex("fffb9cc4")+b"x"*500):
   with self.assertRaises(ValueError):exact_mp3_segment(bad,26)
  for invalid in (False,0,float("nan"),180001):
   with self.assertRaises(ValueError):exact_mp3_segment(b"",invalid)
 def test_word_alignment_header(self):
  sentence="Hello, world."
  row={"ordinal":3,"alignmentSource":"exact","alignment":{"sentence":sentence,"sentenceIndex":3,"words":[
    {"text":"Hello,","charStart":0,"charEnd":6,"startSec":0.075,"endSec":0.425},
    {"text":"world.","charStart":7,"charEnd":13,"startSec":0.475,"endSec":0.925}]}}
  header=word_timing_header(row,3,1000);payload=json.loads(gzip.decompress(base64.b64decode(header)))
  self.assertEqual(payload,{"v":1,"ordinal":3,"hash":hashlib.sha256(sentence.encode()).hexdigest(),"words":[[0,6,75,425],[7,13,475,925]]})
  self.assertNotIn(sentence,str(payload));self.assertIsNone(word_timing_header(row,4,1000))
  self.assertIsNone(word_timing_header({"ordinal":3},3,1000))
  import copy
  bad=copy.deepcopy(row);bad["alignmentSource"]="estimated";self.assertIsNone(word_timing_header(bad,3,1000))
  bad=copy.deepcopy(row);bad["alignment"]["words"][0]["startSec"]=float("nan");self.assertIsNone(word_timing_header(bad,3,1000))
  bad=copy.deepcopy(row);bad["alignment"]["words"][1]["charEnd"]=999;self.assertIsNone(word_timing_header(bad,3,1000))
  bad=copy.deepcopy(row);bad["alignment"]["words"][1]["endSec"]=900;self.assertIsNone(word_timing_header(bad,3,1000))
  bad=copy.deepcopy(row);bad["alignment"]["sentence"]="A\U0001f600";bad["alignment"]["words"]=[{"charStart":1,"charEnd":2,"startSec":0.1,"endSec":0.2}];self.assertIsNone(word_timing_header(bad,3,1000))
  bad["alignment"]["words"][0]["charEnd"]=3;self.assertIsNotNone(word_timing_header(bad,3,1000))
 def test_segment_relay_optional_alignment(self):
  raw=(bytes.fromhex("fffb90c4")+b"x"*413)*10
  duration=round(10*1152000/44100);requested=round(duration*16)+2048
  row={"ordinal":0,"segmentKey":"one","generated":True,"durationMs":duration,"alignmentSource":"exact","alignment":{"sentence":"Hi.","sentenceIndex":0,"words":[{"charStart":0,"charEnd":3,"startSec":0.04,"endSec":0.2}]}}
  class Response:
   status=206
   headers={"Content-Type":"audio/mpeg","Content-Range":f"bytes 0-{requested-1}/100000"}
   def __enter__(self):
    import io
    self.data=io.BytesIO(raw);return self
   def __exit__(self,*args):pass
   def read(self,n):return self.data.read(n)
  opener=Mock();opener.open.return_value=Response()
  api=Mock(side_effect=lambda path,obj=None:{"segments":[row]} if "timeline" in path else {})
  phone=PhoneStream(api,bridge.APIError,bridge.doc_id,opener,Mock(),Mock(),Path("."))
  token="a"*32
  phone.session={"token":token,"keys":{0:"one",1:"two"},"start":0,"ordinal":0,"path":"/fake","instance":"test","url":"http://127.0.0.1:1234/audio?token=abc","sid":"test","last":0}
  for want in (False,True):
   handler=Mock();handler.headers={"X-OpenReader-Want-Word-Timing":"1"} if want else {}
   phone.segment_relay(handler,token,0)
   handler.wfile.write.assert_called_once_with(raw)
   headers=dict((call.args[0],call.args[1]) for call in handler.send_header.call_args_list)
   self.assertEqual("X-OpenReader-Word-Timing" in headers,want)
  phone.session["scope"]="a"*64;phone.session["texts"]={0:"Hi."}
  handler=Mock();handler.headers={"X-OpenReader-Want-Cache":"1"};phone.segment_relay(handler,token,0)
  headers=dict((call.args[0],call.args[1]) for call in handler.send_header.call_args_list)
  self.assertEqual(headers["X-OpenReader-Render-Scope"],"a"*64)
  self.assertEqual(gzip.decompress(base64.b64decode(headers["X-OpenReader-Sentence"])),b"Hi.")
  row["segmentKey"]="different";handler=Mock();handler.headers={"X-OpenReader-Want-Word-Timing":"1"}
  phone.segment_relay(handler,token,0);handler.wfile.write.assert_called_once_with(raw)
  self.assertNotIn("X-OpenReader-Word-Timing",[call.args[0] for call in handler.send_header.call_args_list])
  handler=Mock();handler.headers={"X-OpenReader-Want-Cache":"1"};phone.segment_relay(handler,token,0)
  self.assertNotIn("X-OpenReader-Render-Scope",[call.args[0] for call in handler.send_header.call_args_list])
 def test_render_scope_and_cache_header(self):
  keys={0:"one",1:"two"};texts={0:"First.",1:"Second."};voice={"provider":"kokoro","voice":"am_michael","model":"kokoro","modelSpeed":1}
  scope=render_scope("a"*64,keys,texts,voice)
  self.assertRegex(scope,r"^[a-f0-9]{64}$")
  self.assertEqual(scope,render_scope("a"*64,dict(reversed(list(keys.items()))),texts,dict(reversed(list(voice.items())))))
  for ident,k,t,v in (("b"*64,keys,texts,voice),("a"*64,{**keys,1:"changed"},texts,voice),("a"*64,keys,{**texts,1:"Edited."},voice),("a"*64,keys,texts,{**voice,"voice":"af_heart"}),("a"*64,keys,texts,{**voice,"modelSpeed":1.1})):
   self.assertNotEqual(scope,render_scope(ident,k,t,v))
  self.assertIsNone(render_scope("a"*64,{0:None},texts,voice))
  self.assertEqual(gzip.decompress(base64.b64decode(sentence_header("Testing Unicode \\u03b1"))).decode(),"Testing Unicode \\u03b1")
  self.assertIsNone(sentence_header("x"*100001))
 def test_worker_url(self):
  u=signed_audio_url('http://127.0.0.1:1234/v1/tts-playback/sessions/test/audio?token=abc','test',23)
  self.assertEqual(urllib.parse.parse_qs(urllib.parse.urlsplit(u).query),{'token':['abc'],'fromOrdinal':['23']})
  for url in ['https://example.com/v1/tts-playback/sessions/test/audio?token=a','http://127.0.0.1:1234/api/auth?token=a','http://127.0.0.1:1234/v1/tts-playback/sessions/test/audio?token=a&fromOrdinal=0','http://127.0.0.1:1234/v1/tts-playback/sessions/other/audio?token=a']:
   with self.assertRaises(ValueError):signed_audio_url(url,'test',1)
 def test_plan_and_cursor(self):
  with tempfile.TemporaryDirectory() as d:
   ident='a'*64;sid='test';keys={10:'ten',11:'eleven',12:'twelve'};url='http://127.0.0.1:1234/v1/tts-playback/sessions/test/audio?token=abc'
   def api(path,obj=None):
    if path.endswith('/voice'):return {'provider':'kokoro','voiceName':'Local'}
    if path.endswith('/prepare'):return {'status':'ready','planId':'p','planSignature':'sig','initialPosition':{'segmentOrdinal':10},'segments':[{'ordinal':n,'segmentKey':k,'text':'private'} for n,k in keys.items()]}
    if path=='/reader':return {'source':'saved'}
    if path.endswith('/sessions'):return {'sessionId':sid,'sessionInstanceId':'i','audioUrl':url}
    if path.endswith('/cursor'):return {'audioUrl':url,'playbackActive':obj['playbackActive']}
    if 'limit=1&' in path:return {'segments':[{'ordinal':10,'startMs':50000,'endMs':53000,'generated':True}]}
    if '/timeline' in path:return {'segments':[{'ordinal':10,'startMs':50000,'endMs':53000,'generated':True},{'ordinal':11,'startMs':53000,'endMs':56000,'generated':True},{'ordinal':12,'startMs':56000,'endMs':59000,'generated':False}]}
    raise AssertionError(path)
   phone=PhoneStream(Mock(side_effect=api),bridge.APIError,bridge.doc_id,bridge.OPENER,bridge.read_json,bridge.save_json,Path(d))
   p=phone.prepare(ident);self.assertEqual(p['ordinal'],10);self.assertNotIn('text',str(p)); window=phone.text_window(ident,11); self.assertEqual([x['ordinal'] for x in window['segments']],[10,11,12]); self.assertEqual(window['segments'][0]['text'],'private'); self.assertEqual(set(window['segments'][0]),{'ordinal','text'});
   with self.assertRaises(bridge.APIError):phone.text_window(ident,13)
   s=phone.start(ident,10);self.assertEqual(s['ordinal'],10);self.assertEqual(s['renderScope'],p['renderScope']);self.assertEqual(window['renderScope'],s['renderScope']);self.assertNotIn('url',s);t=phone.tick(s['token'],3500);self.assertEqual(t['ordinal'],11);self.assertEqual(t['timing'],[{'ordinal':10,'startMs':0,'endMs':3000},{'ordinal':11,'startMs':3000,'endMs':6000}]);self.assertEqual(phone.tick(s['token'],7000)['ordinal'],11)
   self.assertEqual(phone.segment_tick(s['token'],12)['ordinal'],12);self.assertEqual(phone.stop(s['token'])['ordinal'],12);self.assertEqual(phone.prepare(ident)['phoneResume'],12)
   with self.assertRaises(bridge.APIError):phone.current(s['token'])
 def test_download_plan_exclusivity_and_position(self):
  with tempfile.TemporaryDirectory() as d:
   ident="a"*64;url="http://127.0.0.1:1234/v1/tts-playback/sessions/test/audio?token=abc"
   live={"source":"saved"};created=[];cursors=[]
   def api(path,obj=None):
    if path.endswith("/voice"):return {"provider":"kokoro","voice":"am_michael"}
    if path.endswith("/prepare"):return {"status":"ready","planId":"p","planSignature":"sig","initialPosition":{"segmentOrdinal":1},"segments":[{"ordinal":n,"segmentKey":str(n),"text":"Synthetic test sentence."} for n in range(5)]}
    if path=="/reader":return live
    if path.endswith("/sessions"):
     created.append(obj);return {"sessionId":"test","sessionInstanceId":str(len(created)),"audioUrl":url}
    if path.endswith("/cursor"):cursors.append(obj);return {"audioUrl":url}
    raise AssertionError(path)
   phone=PhoneStream(api,bridge.APIError,bridge.doc_id,bridge.OPENER,bridge.read_json,bridge.save_json,Path(d))
   plan=phone.download_plan(ident,2,4);self.assertEqual((plan["start"],plan["end"],plan["words"]),(2,4,6));self.assertEqual(created,[])
   whole=phone.download_plan(ident,None,None);self.assertEqual((whole["start"],whole["end"]),(0,5))
   self.assertEqual(whole["renderScope"],plan["renderScope"])
   with self.assertRaises(bridge.APIError):phone.download_plan(ident,3,7)
   playback=phone.start(ident,1)
   with self.assertRaises(bridge.APIError):phone.start(ident,2,4,plan["renderScope"])
   self.assertEqual(phone.current(playback["token"])["ordinal"],1)
   phone.stop(playback["token"]);before=(Path(d)/"phone_positions.json").read_bytes()
   live.update(source="live",playback="playing")
   with self.assertRaises(bridge.APIError):phone.start(ident,2,4,plan["renderScope"])
   live.update(source="saved")
   with self.assertRaises(bridge.APIError):phone.start(ident,2,4,"wrong")
   dl=phone.start(ident,2,4,plan["renderScope"]);self.assertTrue(phone.current(dl["token"])["download"])
   with self.assertRaises(bridge.APIError):phone.segment_audio(dl["token"],4)
   # Fetch an exact numbered MP3 from the same relay used by the downloader.
   frames=(bytes.fromhex("fffb90c4")+b"x"*413)*10
   duration=round(10*1152000/44100);requested=round(duration*16)+2048
   class Response:
    status=206
    headers={"Content-Type":"audio/mpeg","Content-Range":f"bytes 0-{requested-1}/100000"}
    def __enter__(self):self.data=__import__("io").BytesIO(frames);return self
    def __exit__(self,*args):pass
    def read(self,n):return self.data.read(n)
   old_api=phone.api
   def download_api(path,obj=None):
    if "/timeline?" in path:return {"segments":[{"ordinal":3,"segmentKey":"3","generated":True,"durationMs":duration}]}
    return old_api(path,obj)
   phone.api=download_api;phone.opener=Mock();phone.opener.open.return_value=Response()
   handler=Mock();handler.headers={"X-OpenReader-Want-Cache":"1"}
   phone.segment_relay(handler,dl["token"],3)
   handler.wfile.write.assert_called_once_with(frames)
   headers=dict((call.args[0],call.args[1]) for call in handler.send_header.call_args_list)
   self.assertEqual(headers["X-OpenReader-Render-Scope"],plan["renderScope"])
   self.assertEqual(gzip.decompress(base64.b64decode(headers["X-OpenReader-Sentence"])),b"Synthetic test sentence.")
   self.assertEqual(cursors[-1]["ordinal"],3)
   self.assertEqual((Path(d)/"phone_positions.json").read_bytes(),before)
   # Real listening wins; cancelling the batch must not overwrite progress.
   playback2=phone.start(ident,3);self.assertFalse(phone.current(playback2["token"])["download"])
   self.assertEqual((Path(d)/"phone_positions.json").read_bytes(),before)
   with self.assertRaises(bridge.APIError):phone.current(dl["token"])
 def test_background_export_is_independent_and_lossless(self):
  ident="a"*64;scope_id="tts-live-"+"b"*48
  keys={n:str(n) for n in range(4)};texts={n:f"Original synthetic sentence {n}." for n in keys}
  voice={"provider":"kokoro","voice":"am_michael","model":"kokoro","modelSpeed":1}
  scope=render_scope(ident,keys,texts,voice)
  plan={"planId":"p","planSignature":"signature","segments":[{"ordinal":n,"segmentKey":keys[n],"text":texts[n]} for n in keys]}
  raw=[(bytes.fromhex("fffb90c4")+bytes([n])*413)*10 for n in keys]
  duration=round(10*1152000/44100);called=[];rendered=[2];bad=[False]
  def api(path,obj=None):
   called.append((path,obj))
   if path.endswith("/audiobooks"):
    if obj.get("chapter") is None:return {"id":"whole"}
    return {"id":"chapter-"+str(obj["chapter"]),"status":"ready","downloadUrl":"/chapter/"+str(obj["chapter"])}
   if path.endswith("/audiobooks/whole"):
    return {"status":"generating" if rendered[0]<4 else "ready","segments":{"plannedSegments":4,"completedSegments":rendered[0],"chapters":[{"index":i,"plannedSegments":2,"completedSegments":min(2,max(0,rendered[0]-i*2)),"skippedSegments":0} for i in range(2)]}}
   if "/timeline?" in path:
    self.assertIn("tts-export-document-"+"b"*48,path)
    start=int(path.split("minOrdinal=")[1].split("&")[0]);limit=int(path.split("limit=")[1].split("&")[0])
    return {"segments":[{"ordinal":n,"segmentKey":keys[n],"durationMs":duration,"generated":True} for n in range(start,start+limit)]}
   raise AssertionError(path)
  phone=Mock();phone.plan.return_value=(plan,keys,voice)
  def open_export(doc,url):
   self.assertEqual(doc,ident);i=int(url.rsplit("/",1)[1])
   return __import__("io").BytesIO(b"".join(raw[i*2:i*2+2])+(b"extra" if bad[0] else b""))
  reader=Mock(return_value=scope_id)
  bg=BackgroundBook(phone,api,bridge.APIError,reader,open_export)
  j=bg.start(ident,scope);token=j["token"];self.assertEqual(j["renderScope"],scope)
  self.assertTrue(bg.ready(token,0)["ready"]);self.assertEqual(bg.segment(token,0)[0],raw[0]);self.assertEqual(bg.segment(token,1)[0],raw[1])
  self.assertTrue(bg.ready(token,1)["ready"]);self.assertFalse(bg.ready(token,2)["ready"])
  self.assertEqual(bg.ready(token,2)["rendered"],2)
  rendered[0]=4;self.assertTrue(bg.ready(token,2)["ready"])
  bad[0]=True
  with self.assertRaises(bridge.APIError):bg.segment(token,2)
  bad[0]=False;self.assertEqual(bg.segment(token,2)[0],raw[2]);self.assertEqual(bg.segment(token,3)[0],raw[3])
  self.assertEqual(bg.stop(token),{"stopped":True})
  self.assertFalse(any("/cursor" in path or "/cancel" in path for path,_ in called))
  self.assertEqual(len([1 for path,obj in called if path.endswith("/audiobooks") and obj.get("chapter") is None]),1)
  with self.assertRaises(bridge.APIError):bg.segment(token,0)
 def test_cloud_refused(self):
  with tempfile.TemporaryDirectory() as d:
   phone=PhoneStream(Mock(return_value={'provider':'openai'}),bridge.APIError,bridge.doc_id,bridge.OPENER,bridge.read_json,bridge.save_json,Path(d))
   with self.assertRaises(bridge.APIError):phone.prepare('a'*64)