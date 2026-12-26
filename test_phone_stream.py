import unittest,tempfile,urllib.parse
from pathlib import Path
from unittest.mock import Mock
import bridge
from phone_stream import PhoneStream,signed_audio_url,exact_mp3_segment
class PhoneTests(unittest.TestCase):
 def test_whole_frame_cut(self):
  frames=[bytes.fromhex("fffb90c4")+b"x"*413,bytes.fromhex("fffb92c4")+b"y"*414]*6
  data=b"".join(frames)
  self.assertEqual(exact_mp3_segment(data,round(10*1152000/44100)),b"".join(frames[:10]))
  with self.assertRaises(ValueError):exact_mp3_segment(data[:100],260)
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
   s=phone.start(ident,10);self.assertEqual(s['ordinal'],10);self.assertNotIn('url',s);t=phone.tick(s['token'],3500);self.assertEqual(t['ordinal'],11);self.assertEqual(t['timing'],[{'ordinal':10,'startMs':0,'endMs':3000},{'ordinal':11,'startMs':3000,'endMs':6000}]);self.assertEqual(phone.tick(s['token'],7000)['ordinal'],11)
   self.assertEqual(phone.segment_tick(s['token'],12)['ordinal'],12);self.assertEqual(phone.stop(s['token'])['ordinal'],12);self.assertEqual(phone.prepare(ident)['phoneResume'],12)
   with self.assertRaises(bridge.APIError):phone.current(s['token'])
 def test_cloud_refused(self):
  with tempfile.TemporaryDirectory() as d:
   phone=PhoneStream(Mock(return_value={'provider':'openai'}),bridge.APIError,bridge.doc_id,bridge.OPENER,bridge.read_json,bridge.save_json,Path(d))
   with self.assertRaises(bridge.APIError):phone.prepare('a'*64)