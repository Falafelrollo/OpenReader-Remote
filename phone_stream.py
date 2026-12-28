from __future__ import annotations
import base64, gzip, hashlib, io, json, math, re, secrets, tempfile, threading, time, urllib.parse, urllib.request, urllib.error

TOKEN=re.compile(r"[A-Za-z0-9_-]{32}\Z")
SID=re.compile(r"[A-Za-z0-9_-]{1,128}\Z")
RANGE=re.compile(r"bytes=(?:[0-9]{1,18}-[0-9]{0,18}|-[0-9]{1,18})\Z")

def signed_audio_url(url, sid, start):
    if not isinstance(url,str) or not SID.fullmatch(sid): raise ValueError("Invalid worker session")
    u=urllib.parse.urlsplit(url)
    q=urllib.parse.parse_qs(u.query,keep_blank_values=True)
    if (u.scheme!="http" or u.hostname!="127.0.0.1" or u.port is None or u.username or u.password or u.fragment
        or u.path!=f"/v1/tts-playback/sessions/{sid}/audio" or set(q)!={"token"} or len(q["token"])!=1 or not q["token"][0]):
        raise ValueError("Unexpected local worker audio URL")
    q["fromOrdinal"]=[str(start)]
    return urllib.parse.urlunsplit((u.scheme,u.netloc,u.path,urllib.parse.urlencode(q,doseq=True),""))

def read_exact(response,length):
    """Read exactly length bytes without ever asking for bytes after them."""
    if length<0:raise ValueError("Invalid read length")
    parts=bytearray()
    while len(parts)<length:
        chunk=response.read(length-len(parts))
        if not chunk:raise ValueError("Incomplete MP3 fragment")
        if len(chunk)>length-len(parts):raise ValueError("Unexpected audio response")
        parts.extend(chunk)
    return bytes(parts)

def read_mp3_segment(response,duration_ms):
    """Read only the exact complete CBR MPEG-1 Layer III frames of a sentence.

    The worker strips ID3 and reports duration rounded to 10ms. Reading a
    generous range in one call can block on the next sentence: progressive
    audio sends each completed segment, then waits for pending ones. Stop as
    soon as this segment's frame count is satisfied, even if the HTTP range
    advertises more bytes.
    """
    if type(duration_ms) not in (int,float) or not 0<duration_ms<=180000:raise ValueError("Invalid segment duration")
    raw=bytearray();count=None;sample_rate=None
    bitrates=(0,32,40,48,56,64,80,96,112,128,160,192,224,256,320,0)
    while count is None or count>0:
        header=read_exact(response,4)
        h=int.from_bytes(header,"big")
        if (h&0xffe00000)!=0xffe00000 or ((h>>19)&3)!=3 or ((h>>17)&3)!=1:raise ValueError("Unexpected MP3 frame")
        index=(h>>10)&3;rate=(44100,48000,32000,0)[index];kb=bitrates[(h>>12)&15]
        if not rate or kb!=128:raise ValueError("Unexpected stream encoding")
        if sample_rate is None:sample_rate=rate;count=max(1,round(duration_ms*rate/1152000))
        elif rate!=sample_rate:raise ValueError("Changing MP3 sample rate")
        size=144000*kb//rate+((h>>9)&1)
        raw.extend(header);raw.extend(read_exact(response,size-4));count-=1
    return bytes(raw)

def exact_mp3_segment(data,duration_ms):
    return read_mp3_segment(io.BytesIO(data),duration_ms)

MAX_WORD_HEADER=6000
MAX_WORD_JSON=32768
MAX_WORDS=512

def word_timing_header(row,ordinal,duration_ms):
    """Return bounded optional timing metadata for this exact generated MP3.
    Offsets are UTF-16 (matching OpenReader JS and Android String). The phone
    verifies the hash of the displayed sentence before applying any spans.
    Never make otherwise valid audio fail because alignment is unavailable.
    """
    try:
        if row.get("ordinal")!=ordinal or row.get("alignmentSource") not in (None,"exact"):return None
        a=row.get("alignment")
        if not isinstance(a,dict) or a.get("sentenceIndex")!=ordinal:return None
        sentence=a.get("sentence");words=a.get("words")
        if not isinstance(sentence,str) or not sentence or len(sentence)>100000 or not isinstance(words,list) or not 1<=len(words)<=MAX_WORDS:return None
        utf16=sentence.encode("utf-16-le");length=len(utf16)//2
        data=[];last=-1
        for word in words:
            if not isinstance(word,dict):return None
            first,end,start_sec,end_sec=word.get("charStart"),word.get("charEnd"),word.get("startSec"),word.get("endSec")
            if type(first) is not int or type(end) is not int or not 0<=first<end<=length:return None
            # A range cannot split a surrogate pair.
            utf16[first*2:end*2].decode("utf-16-le")
            if type(start_sec) not in (int,float) or type(end_sec) not in (int,float) or not math.isfinite(start_sec) or not math.isfinite(end_sec) or not 0<=start_sec<end_sec:return None
            start=round(start_sec*1000);finish=round(end_sec*1000)
            if start<last or finish<=start or finish>duration_ms+100:return None
            last=start;data.append([first,end,start,finish])
        raw=json.dumps({"v":1,"ordinal":ordinal,"hash":hashlib.sha256(sentence.encode("utf-8")).hexdigest(),"words":data},separators=(",",":")).encode("utf-8")
        if len(raw)>MAX_WORD_JSON:return None
        header=base64.b64encode(gzip.compress(raw,mtime=0)).decode("ascii")
        return header if len(header)<=MAX_WORD_HEADER else None
    except (ValueError,TypeError,UnicodeError,OverflowError,AttributeError):
        return None

def render_scope(ident,keys,text_rows,voice):
    """Stable identity of a prepared render; never use the transient session token."""
    if not keys or any(not isinstance(k,str) or not k for k in keys.values()):return None
    settings={k:voice.get(k) for k in ("provider","model","modelId","voice","voiceName","modelSpeed","settings")}
    payload=[1,ident,settings,[[n,keys[n],text_rows.get(n,"")] for n in sorted(keys)]]
    return hashlib.sha256(json.dumps(payload,ensure_ascii=False,sort_keys=True,separators=(",",":")).encode("utf-8")).hexdigest()

def sentence_header(text):
    if not isinstance(text,str) or not text or len(text)>100000:return None
    encoded=base64.b64encode(gzip.compress(text.encode("utf-8"),mtime=0)).decode("ascii")
    return encoded if len(encoded)<=2500 else None

class PhoneStream:
    def __init__(self,api,api_error,doc_id,opener,read_json,save_json,state):
        self.api,self.error,self.doc_id,self.opener=api,api_error,doc_id,opener
        self.read_json,self.save_json,self.state=read_json,save_json,state
        self.lock=threading.RLock();self.session=None;self.text_cache=None;self.closing=0
    def fail(self,status,msg): raise self.error(status,{"error":msg})
    def ordinal(self,v):
        if type(v) is not int or not 0<=v<=10_000_000: self.fail(400,"Invalid sentence position")
        return v
    def plan(self,ident):
        voice=self.api(f"/documents/{ident}/playback/voice")
        # User requested PC-generated sound; do not unexpectedly invoke a paid/cloud provider.
        if voice.get("provider")!="kokoro": self.fail(403,"Select the local Kokoro voice in OpenReader for phone playback.")
        plan=self.api(f"/documents/{ident}/playback/prepare",{})
        if plan.get("status")!="ready": self.fail(409,"OpenReader is preparing this book. Try again shortly.")
        keys={x["ordinal"]:x.get("segmentKey") for x in plan.get("segments",[]) if type(x.get("ordinal")) is int}
        if not keys: self.fail(409,"No readable sentences in this book")
        text_rows={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
        scope=render_scope(ident,keys,text_rows,voice)
        with self.lock:self.text_cache=(ident,time.monotonic(),text_rows,max(keys)+1,scope)
        return plan,keys,voice
    def text_window(self,ident,ordinal):
        with self.lock:cached=self.text_cache
        if not cached or cached[0]!=ident or time.monotonic()-cached[1]>900:
            self.plan(ident)
            with self.lock:cached=self.text_cache
        if not cached or cached[0]!=ident:self.fail(409,"Try loading text again")
        rows,count,scope=cached[2:]
        if ordinal not in rows:self.fail(400,"Sentence is not in this book")
        start=max(0,ordinal-20);end=min(count,start+100)
        return {"documentId":ident,"count":count,"renderScope":scope,"segments":[{"ordinal":n,"text":rows[n]} for n in range(start,end) if n in rows]}
    def prepare(self,ident):
        plan,keys,voice=self.plan(ident)
        position=(plan.get("initialPosition") or {}).get("segmentOrdinal",min(keys))
        if position not in keys: position=min(keys)
        saved=self.read_json(self.state/"phone_positions.json").get(ident,{})
        resume=saved.get("ordinal") if saved.get("ordinal") in keys and keys[saved["ordinal"]]==saved.get("key") else None
        scope=render_scope(ident,keys,{x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys},voice)
        return {"ordinal":position,"phoneResume":resume,"count":max(keys)+1,"renderScope":scope,"voice":voice.get("voiceName") or voice.get("voice"),"provider":"kokoro"}
    def current(self,token):
        with self.lock:
            if not isinstance(token,str) or not TOKEN.fullmatch(token) or not self.session or self.session["token"]!=token: self.fail(404,"Phone session ended; press Play again.")
            return self.session
    def persist(self,s):
        if s.get("download"):return
        k=s["keys"].get(s["ordinal"])
        if not k: return
        with self.lock:
            data=self.read_json(self.state/"phone_positions.json"); data[s["doc"]]={"ordinal":s["ordinal"],"key":k,"updated":time.time()};self.save_json(self.state/"phone_positions.json",data)
    def cursor(self,s,active,renew=False):
        data={"ordinal":s["ordinal"],"sessionInstanceId":s["instance"],"playbackActive":active}
        if renew: data["renewAudio"]=True
        result=self.api(s["path"]+"/cursor",data)
        if renew and result.get("audioUrl"):
            s["url"]=signed_audio_url(result["audioUrl"],s["sid"],s["start"])
        s["last"]=time.monotonic()
        return result
    def stop(self,token=None):
        with self.lock:
            s=self.session
            if s is None or (token is not None and s["token"]!=token):return {"stopped":True}
            self.session=None;self.closing+=1
        try:
            try:self.cursor(s,False)
            except Exception:pass
            try:self.persist(s)
            except Exception:pass
            return {"stopped":True,"ordinal":s["ordinal"]}
        finally:
            with self.lock:self.closing-=1
    def download_plan(self,ident,start,end):
        plan,keys,voice=self.plan(ident)
        texts={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
        scope=render_scope(ident,keys,texts,voice)
        if start is None:start=min(keys)
        if end is None:end=max(keys)+1
        self.download_range(keys,start,end)
        if not scope:self.fail(409,"This reading plan cannot be saved safely.")
        words=sum(len(texts.get(n,"").split()) for n in range(start,end))
        # 128 kbps, approximately 175 WPM at 1x, plus room for metadata.
        size=max((end-start)*2048,round(words*60/175*16000*1.10))
        return {"documentId":ident,"start":start,"end":end,"count":max(keys)+1,"renderScope":scope,
            "voice":voice.get("voiceName") or voice.get("voice"),"words":words,"estimatedBytes":size,"ordinal":start}
    def download_range(self,keys,start,end):
        if type(start) is not int or type(end) is not int or not 0<=start<end<=max(keys)+1 or end-start>1_000_000:
            self.fail(400,"Invalid or oversized download range")
        if any(n not in keys or not keys[n] for n in range(start,end)):
            self.fail(409,"The selected range contains unavailable sentences.")
    def start(self,ident,ordinal,download_end=None,expected_scope=None):
        download=download_end is not None
        if download:
            # OpenReader uses one canonical live session per document/render.
            # Never replace a live phone or desktop session for a batch download.
            with self.lock:
                if self.session or self.closing:self.fail(423,"Pause phone playback and wait for its connection to close before downloading.")
        else:self.stop()
        plan,keys,voice=self.plan(ident)
        if ordinal is None:
            ordinal=(plan.get("initialPosition") or {}).get("segmentOrdinal",min(keys))
        if ordinal not in keys:self.fail(400,"Sentence is not in this book")
        text_rows={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
        scope=render_scope(ident,keys,text_rows,voice)
        if download:
            self.download_range(keys,ordinal,download_end)
            if not scope or scope!=expected_scope:self.fail(409,"The book or voice changed. Choose the download again.")
        # Normal playback may hand off the same desktop book; downloads must wait.
        try: live=self.api("/reader")
        except self.error:
            if download:raise
            live={}
        if download and live.get("source")=="live" and live.get("playback") in ("playing","preparing"):
            self.fail(423,"Pause OpenReader Desktop playback before downloading.")
        if not download and live.get("source")=="live" and (live.get("document") or {}).get("id")==ident and live.get("playback") in ("playing","preparing"):
            out=self.api("/reader/commands",{"type":"pause","documentId":ident}).get("outcome")
            if out not in ("done","sent"):self.fail(409,"Pause this book on the PC before starting the phone.")
        s0=self.api(f"/documents/{ident}/playback/sessions",{"planId":plan["planId"],"planSignature":plan["planSignature"],"ordinal":ordinal})
        sid=s0.get("sessionId","")
        if not SID.fullmatch(sid) or not s0.get("sessionInstanceId"):self.fail(502,"OpenReader did not return a valid playback session")
        try:url=signed_audio_url(s0["audioUrl"],sid,ordinal)
        except (ValueError,KeyError):self.fail(502,"OpenReader returned an unexpected worker audio address")
        s={"download":download,"end":download_end,"scope":scope,"texts":text_rows,"token":secrets.token_urlsafe(24),"sid":sid,"doc":ident,"instance":s0["sessionInstanceId"],"path":f"/documents/{ident}/playback/sessions/{sid}","start":ordinal,"ordinal":ordinal,"keys":keys,"count":max(keys)+1,"url":url,"last":time.monotonic(),"lastSaved":0}
        with self.lock:self.session=s
        try:self.cursor(s,True,True)
        except Exception:
            self.stop(s["token"]);raise
        return {"token":s["token"],"ordinal":ordinal,"count":s["count"],"renderScope":scope,"voice":voice.get("voiceName") or voice.get("voice")}
    def tick(self,token,position):
        s=self.current(token)
        # Relative MP3 time is anchored by the chosen initial sentence in the canonical timeline.
        s["last"]=time.monotonic()
        path=s["path"]+"/timeline"
        startrow=self.api(path+f"?minOrdinal={s['start']}&limit=1&rows=window").get("segments",[])
        if not startrow or startrow[0].get("ordinal")!=s["start"]:self.fail(502,"Playback timeline not ready")
        anchor=startrow[0].get("startMs")
        if not isinstance(anchor,(int,float)):self.fail(502,"Playback timeline not ready")
        # The cursor only advances through generated segments, not estimates.
        target=anchor+position
        rows=self.api(path+f"?minOrdinal={max(s['start'],s['ordinal']-1)}&limit=64&rows=window").get("segments",[])
        ordinal=s["ordinal"];timing=[]
        for row in rows:
            n=row.get("ordinal"); begin=row.get("startMs"); end=row.get("endMs")
            if type(n) is not int or n not in s["keys"] or not isinstance(begin,(int,float)) or not isinstance(end,(int,float)):continue
            if n>=s["start"] and (row.get("generated") or row.get("audioState")=="ready"):
                timing.append({"ordinal":n,"startMs":max(0,round(begin-anchor)),"endMs":max(0,round(end-anchor))})
                if begin<=target:ordinal=n
        s["ordinal"]=ordinal
        self.cursor(s,True)
        if time.monotonic()-s["lastSaved"]>5:
            self.persist(s);s["lastSaved"]=time.monotonic()
        return {"ordinal":ordinal,"count":s["count"],"timing":timing}
    def segment_tick(self,token,n):
        s=self.current(token)
        if n not in s["keys"] or n<s["start"] or n>s["ordinal"]+32:self.fail(400,"Invalid playback segment")
        s["ordinal"]=n;self.cursor(s,True)
        if time.monotonic()-s["lastSaved"]>5:self.persist(s);s["lastSaved"]=time.monotonic()
        return {"ordinal":n,"count":s["count"]}
    def segment_audio(self,token,n,with_timing=False,with_cache=False):
        s=self.current(token)
        if s.get("download"):
            if n not in s["keys"] or not s["start"]<=n<s["end"] or n<s["ordinal"]:self.fail(400,"Invalid download segment")
            # Move the generation window directly to the next missing ordinal.
            # Cache hits can skip large spans; no reading position is persisted.
            self.current(token)
            # If desktop playback resumed, yield rather than moving its cursor.
            live=self.api("/reader")
            if live.get("source")=="live" and live.get("playback") in ("playing","preparing"):
                self.stop(token);self.fail(409,"Download paused because desktop playback resumed.")
            s["ordinal"]=n
        elif n not in s["keys"] or n<s["start"] or n>s["ordinal"]+12:self.fail(400,"Invalid audio segment")
        self.cursor(s,True,True)
        deadline=time.monotonic()+35
        while True:
            self.current(token)
            rows=self.api(s["path"]+f"/timeline?minOrdinal={n}&limit=1&rows=window").get("segments",[])
            row=rows[0] if rows and rows[0].get("ordinal")==n else {}
            if row.get("generated") or row.get("audioState")=="ready":break
            if time.monotonic()>deadline:self.fail(503,"Audio segment is still preparing")
            time.sleep(.4)
        duration=row.get("durationMs")
        if not isinstance(duration,(int,float)) or not 0<duration<=180000:self.fail(502,"Invalid audio timing")
        u=urllib.parse.urlsplit(s["url"]);query=urllib.parse.parse_qs(u.query);query["fromOrdinal"]=[str(n)]
        url=urllib.parse.urlunsplit((u.scheme,u.netloc,u.path,urllib.parse.urlencode(query,doseq=True),""))
        length=round(duration*16)+2048
        try:
            with self.opener.open(urllib.request.Request(url,headers={"Range":f"bytes=0-{length-1}","Accept":"audio/mpeg"}),timeout=45) as response:
                if response.status!=206 or response.headers.get("Content-Type","").split(";")[0]!="audio/mpeg":self.fail(502,"Unexpected segment audio response")
                # The range is an upper bound because frame padding can vary.
                # A Content-Range ending earlier is valid for the final slot.
                match=re.fullmatch(r"bytes 0-([0-9]+)/([0-9]+)",response.headers.get("Content-Range",""))
                if not match or int(match[1])>=length or int(match[1])>=int(match[2]):
                    self.fail(502,"Unexpected segment audio range")
                raw=read_mp3_segment(response,duration)
                if with_timing or with_cache:
                    matches=row.get("segmentKey")==s["keys"].get(n)
                    header=word_timing_header(row,n,duration) if matches else None
                    if with_cache:
                        return raw,header,s.get("scope") if matches else None,sentence_header(s.get("texts",{}).get(n)) if matches else None
                    return raw,header
                return raw
        except (ValueError,OSError) as exc:self.fail(502,"Could not read exact MP3 segment")
    def segment_relay(self,handler,token,n):
        want=handler.headers.get("X-OpenReader-Want-Word-Timing")=="1"
        cache=handler.headers.get("X-OpenReader-Want-Cache")=="1"
        scope=text=None
        if cache:raw,alignment,scope,text=self.segment_audio(token,n,True,True)
        elif want:raw,alignment=self.segment_audio(token,n,True)
        else:raw=self.segment_audio(token,n);alignment=None
        handler.send_response(200);handler.send_header("Content-Type","audio/mpeg");handler.send_header("Content-Length",str(len(raw)));handler.send_header("Cache-Control","no-store")
        if alignment:handler.send_header("X-OpenReader-Word-Timing",alignment)
        if scope:
            handler.send_header("X-OpenReader-Render-Scope",scope)
            if text:handler.send_header("X-OpenReader-Sentence",text)
        handler.end_headers()
        try:handler.wfile.write(raw)
        except OSError:pass
    def path(self,method,path,body):
        if method!="POST" or not isinstance(body,dict):self.fail(400,"Invalid phone request")
        if path=="/v1/phone/download-plan":
            return self.download_plan(self.doc_id(body.get("documentId")),self.ordinal(body["start"]) if body.get("start") is not None else None,self.ordinal(body["end"]) if body.get("end") is not None else None)
        if path=="/v1/phone/download-start":
            return self.start(self.doc_id(body.get("documentId")),self.ordinal(body.get("start")),self.ordinal(body.get("end")),body.get("renderScope"))
        if path=="/v1/phone/prepare":return self.prepare(self.doc_id(body.get("documentId")))
        if path=="/v1/phone/text":return self.text_window(self.doc_id(body.get("documentId")),self.ordinal(body.get("ordinal")))
        if path=="/v1/phone/start":return self.start(self.doc_id(body.get("documentId")),self.ordinal(body["ordinal"]) if body.get("ordinal") is not None else None)
        if path=="/v1/phone/segment-tick":return self.segment_tick(body.get("token"),self.ordinal(body.get("ordinal")))
        if path=="/v1/phone/tick":
            v=body.get("positionMs")
            if type(v) is not int or not 0<=v<=2147483647:self.fail(400,"Invalid playback time")
            return self.tick(body.get("token"),v)
        if path=="/v1/phone/stop":
            s=self.current(body.get("token"));return self.stop(s["token"])
        self.fail(404,"Not found")
    def relay(self,handler,token):
        s=self.current(token);rng=handler.headers.get("Range")
        if rng and not RANGE.fullmatch(rng): self.fail(416,"Only one byte range is supported")
        # Refresh the short-lived worker signature without revealing it or the OAuth token.
        self.cursor(s,True,True)
        h={"Accept":"audio/mpeg"}
        if rng:h["Range"]=rng
        try:up=self.opener.open(urllib.request.Request(s["url"],headers=h),timeout=45)
        except urllib.error.HTTPError as e:self.fail(e.code,"OpenReader audio stream unavailable")
        except OSError:self.fail(503,"Cannot reach OpenReader audio worker")
        with up:
            if up.status not in (200,206) or up.headers.get("Content-Type","").split(";")[0]!="audio/mpeg":self.fail(502,"Unexpected worker audio response")
            handler.send_response(up.status);handler.send_header("Content-Type","audio/mpeg");handler.send_header("Cache-Control","no-store")
            for k in ("Content-Length","Content-Range","Accept-Ranges"):
                v=up.headers.get(k)
                if v:handler.send_header(k,v)
            handler.end_headers()
            try:
                while True:
                    with self.lock:
                        if self.session is not s:break
                    b=up.read(16384)
                    if not b:break
                    handler.wfile.write(b);handler.wfile.flush()
            except (OSError,ValueError):pass
    def sweep(self):
        while True:
            time.sleep(5)
            with self.lock:s=self.session
            if s and time.monotonic()-s["last"]>40:self.stop(s["token"])

class BackgroundBook:
    """Independent whole-document export generation. The download never seeks
    or activates the live playback session. Completed export chapter MP3s are
    losslessly split using verified canonical timeline frame counts.
    """
    def __init__(self,phone,api,api_error,read_session,open_export):
        self.phone,self.api,self.error=phone,api,api_error
        self.read_session,self.open_export=read_session,open_export
        self.lock=threading.RLock();self.job=None
    def fail(self,status,msg):raise self.error(status,{"error":msg})
    def current(self,token):
        j=self.job
        if not isinstance(token,str) or not TOKEN.fullmatch(token) or j is None or j["token"]!=token:
            self.fail(404,"Background transfer ended; resume the download.")
        return j
    def drop_group(self,j):
        if j.get("file") is not None:j["file"].close()
        j["file"]=None;j["index"]={};j["loaded"]=-1
    def start(self,ident,expected):
        with self.lock:
            plan,keys,voice=self.phone.plan(ident)
            texts={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
            scope=render_scope(ident,keys,texts,voice)
            if not scope or scope!=expected:self.fail(409,"The book or voice changed. Choose the download again.")
            count=max(keys)+1;self.phone.download_range(keys,0,count)
            old=self.job
            if old and old["doc"]==ident and old["scope"]==scope:
                return {"token":old["token"],"renderScope":scope,"count":count}
            # Derive the released export session id from the authorized live
            # canonical id; never guess a storage key or mint a worker token.
            sid=self.read_session(ident,plan,scope)
            match=re.fullmatch(r"tts-live-([a-f0-9]{48})",sid)
            if not match:self.fail(409,"This OpenReader version does not support verified background transfer.")
            settings={"provider":"kokoro","format":"mp3","speed":1,"includeProgress":True}
            for k in ("model","voice","modelSpeed"):
                if voice.get(k) is not None:settings[k]=voice[k]
            path=f"/documents/{ident}/audiobooks"
            result=self.api(path,settings)
            aid=result.get("id","")
            if not isinstance(aid,str) or not SID.fullmatch(aid):self.fail(502,"Invalid audiobook job")
            if old:self.drop_group(old)
            self.job={"token":secrets.token_urlsafe(24),"doc":ident,"scope":scope,"count":count,"keys":keys,"texts":texts,
                "plan":plan,"sid":"tts-export-document-"+match[1],"settings":settings,"path":path,"aid":aid,
                "groups":{},"artifacts":{},"file":None,"index":{},"loaded":-1,"rendered":0}
            return {"token":self.job["token"],"renderScope":scope,"count":count}
    def group_for(self,j,segments,n):
        if not isinstance(segments,dict):return None
        chapters=segments.get("chapters")
        if not isinstance(chapters,list) or not chapters:return None
        if segments.get("plannedSegments")!=j["count"]:self.fail(409,"Export and playback plans differ.")
        cursor=0;selected=None
        for i,row in enumerate(chapters):
            planned=row.get("plannedSegments")
            if row.get("index")!=i or type(planned) is not int or planned<=0:self.fail(502,"Invalid audiobook chapter list")
            end=cursor+planned
            if cursor<=n<end:selected=(i,cursor,end,row)
            cursor=end
        if cursor!=j["count"] or selected is None:self.fail(409,"Export chapter boundaries do not match the reading plan.")
        return selected
    def ready(self,token,n):
        with self.lock:
            j=self.current(token)
            if type(n) is not int or not 0<=n<j["count"]:self.fail(400,"Invalid background sentence")
            if any(start<=n<end for start,end,_ in j["groups"].values()):
                return {"ready":True,"rendered":j["rendered"],"count":j["count"]}
            whole=self.api(j["path"]+"/"+j["aid"]);segments=whole.get("segments")
            group=self.group_for(j,segments,n)
            progress=segments.get("completedSegments",0) if isinstance(segments,dict) else 0
            rendered=max(0,min(j["count"],progress)) if type(progress) is int else 0
            j["rendered"]=rendered
            report={"ready":False,"rendered":rendered,"count":j["count"]}
            if group is None:
                if whole.get("status") in ("failed","cancelled","stopped","usage_limited","interrupted"):self.fail(409,"OpenReader background rendering stopped. Resume the download.")
                return report
            i,start,end,g=group
            skipped=g.get("skippedSegments",0)
            if type(skipped) is int and skipped>0:self.fail(409,"OpenReader skipped audio in this chapter. The book is not fully saved.")
            if g.get("completedSegments")!=end-start:
                if whole.get("status") in ("failed","cancelled","stopped","usage_limited","interrupted"):self.fail(409,"OpenReader background rendering stopped. Resume the download.")
                return report
            artifact=j["artifacts"].get(i)
            if artifact is None:
                artifact=self.api(j["path"],{**j["settings"],"chapter":i})
            elif artifact.get("status")!="ready":
                aid=artifact.get("id","")
                if not isinstance(aid,str) or not SID.fullmatch(aid):self.fail(502,"Invalid chapter export job")
                artifact=self.api(j["path"]+"/"+aid)
            j["artifacts"][i]=artifact
            if artifact.get("status") in ("failed","cancelled","stopped","usage_limited","interrupted"):self.fail(409,"Chapter export did not finish. Resume the download.")
            if artifact.get("status")!="ready":return report
            if not isinstance(artifact.get("downloadUrl"),str):self.fail(502,"Chapter audio URL unavailable")
            j["groups"][i]=(start,end,artifact["downloadUrl"])
            return {**report,"ready":True}
    def timeline(self,j,start,end):
        sid=j["sid"];rows=[]
        for n in range(start,end,128):
            limit=min(128,end-n)
            path=lambda v:f"/documents/{j['doc']}/playback/sessions/{v}/timeline?minOrdinal={n}&limit={limit}&rows=window"
            try:r=self.api(path(sid))
            except self.error as e:
                if e.status not in (404,410):raise
                # A long export can outlive its timeline lease. Read the
                # same render's live timeline, without moving its cursor.
                sid=self.read_session(j["doc"],j["plan"],j["scope"]);r=self.api(path(sid))
            batch=r.get("segments",[])
            if len(batch)!=limit:self.fail(409,"Canonical export timeline is incomplete.")
            for row,ordinal in zip(batch,range(n,n+limit)):
                if row.get("ordinal")!=ordinal or row.get("segmentKey")!=j["keys"].get(ordinal) or not (row.get("generated") or row.get("audioState")=="ready"):
                    self.fail(409,"Export audio does not match the selected book and voice.")
                rows.append(row)
        return rows
    def load_group(self,j,i,start,end,url):
        rows=self.timeline(j,start,end)
        # One chapter at a time; large groups spill to an automatically
        # closed temporary file, not RAM. Never publish until EOF matches.
        tmp=tempfile.TemporaryFile();index={}
        try:
            with self.open_export(j["doc"],url) as r:
                for n,row in zip(range(start,end),rows):
                    duration=row.get("durationMs")
                    raw=read_mp3_segment(r,duration);offset=tmp.tell();tmp.write(raw)
                    index[n]=(offset,len(raw),word_timing_header(row,n,duration))
                if r.read(1):self.fail(409,"Export MP3 contains extra frames; refusing to misalign text.")
            self.drop_group(j);j["file"]=tmp;j["index"]=index;j["loaded"]=i
        except (ValueError,OSError) as exc:
            tmp.close();self.fail(409,"Export MP3 frames did not match the sentence timeline.")
        except Exception:
            tmp.close();raise
    def segment(self,token,n):
        with self.lock:
            j=self.current(token)
            match=next(((i,*g) for i,g in j["groups"].items() if g[0]<=n<g[1]),None)
            if match is None:self.fail(503,"Background chapter is still rendering.")
            i,start,end,url=match
            if j["loaded"]!=i:self.load_group(j,i,start,end,url)
            offset,length,timing=j["index"][n];j["file"].seek(offset)
            data=read_exact(j["file"],length)
            return data,timing,j["scope"],sentence_header(j["texts"].get(n))
    def relay(self,handler,token,n):
        raw,timing,scope,text=self.segment(token,n)
        handler.send_response(200);handler.send_header("Content-Type","audio/mpeg");handler.send_header("Content-Length",str(len(raw)));handler.send_header("Cache-Control","no-store")
        handler.send_header("X-OpenReader-Render-Scope",scope)
        if timing:handler.send_header("X-OpenReader-Word-Timing",timing)
        if text:handler.send_header("X-OpenReader-Sentence",text)
        handler.end_headers()
        try:handler.wfile.write(raw)
        except OSError:pass
    def stop(self,token):
        with self.lock:
            j=self.current(token);self.drop_group(j);self.job=None
        # The requested OpenReader whole-book generation continues; the
        # same cached export can be resumed later without rendering twice.
        return {"stopped":True}
