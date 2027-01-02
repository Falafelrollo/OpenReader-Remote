from __future__ import annotations
import base64, gzip, hashlib, io, json, math, re, secrets, tempfile, threading, time, urllib.parse, urllib.request, urllib.error
from contextlib import contextmanager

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

REFRESH_REVISION="kokoro-medial-apostrophes-v1"
REFRESH_REVISION_V2="kokoro-dialogue-no-v2"
REFRESH_REVISIONS=(REFRESH_REVISION,REFRESH_REVISION_V2)
HEX64=re.compile(r"[a-f0-9]{64}\Z")

class PronunciationRefresh:
    """Bridge-owned correction cache; canonical OpenReader audio remains intact."""
    def __init__(self,phone,api,api_error,state,owner,gate,ensure_available):
        self.phone,self.api,self.error=phone,api,api_error
        self.state,self.owner=state,owner
        self.gate,self.ensure_available=gate,ensure_available
        self.lock=threading.RLock();self.job=None;self.active=False
    def fail(self,status,message):
        raise self.error(status,{"error":message})
    @contextmanager
    def operation(self):
        with self.gate:
            self.ensure_available()
            with self.lock:
                if self.active:self.fail(423,"Another pronunciation refresh is running.")
                self.active=True
        try:yield
        finally:
            with self.lock:self.active=False
    def busy(self):
        with self.lock:return self.active
    def path(self,doc,scope,n,owner=None,revision=REFRESH_REVISION):
        owner=owner or self.owner()
        if not all(isinstance(v,str) and HEX64.fullmatch(v) for v in (owner,doc,scope)) or type(n) is not int or n<0:return None
        # A three-level owner/document/scope path exceeds legacy Windows
        # MAX_PATH even under an ordinary LOCALAPPDATA directory. Hash the
        # complete, validated tuple without dropping any identity boundary.
        if revision not in REFRESH_REVISIONS:return None
        cache_key=hashlib.sha256((owner+"\n"+doc+"\n"+scope).encode("ascii")).hexdigest()
        return self.state/("pronunciation-refresh-v2" if revision==REFRESH_REVISION_V2 else "pronunciation-refresh-v1")/cache_key/(str(n)+".json")
    def _checked(self,record,n,key,text,scope,identity=None,revision=REFRESH_REVISION):
        try:
            if not isinstance(record,dict) or record.get("revision")!=revision or record.get("scope")!=scope or record.get("ordinal")!=n or record.get("segmentKey")!=key:return None
            if identity is not None and record.get("identity")!=identity:return None
            if not isinstance(text,str) or not text or record.get("textHash")!=hashlib.sha256(text.encode("utf-8")).hexdigest():return None
            data=record.get("audio")
            if not isinstance(data,str) or len(data)>4_266_672:return None
            raw=base64.b64decode(data,validate=True)
            if not 4<=len(raw)<=3_200_000 or record.get("audioHash")!=hashlib.sha256(raw).hexdigest():return None
            duration=record.get("durationMs")
            if type(duration) not in (int,float) or not 0<duration<=180000:return None
            if exact_mp3_segment(raw,duration)!=raw:return None
            alignment=record.get("alignment")
            if not isinstance(alignment,dict) or alignment.get("sentence")!=text:return None
            timing=word_timing_header({"ordinal":n,"alignment":alignment},n,duration)
            if not timing:return None
            return raw,timing,sentence_header(text)
        except (ValueError,TypeError,UnicodeError,OverflowError,OSError):return None
    def read(self,doc,scope,n,key,text,identity=None,owner=None,revision=REFRESH_REVISION):
        try:
            folder="pronunciation-refresh-v2" if revision==REFRESH_REVISION_V2 else "pronunciation-refresh-v1"
            if not (self.state/folder).is_dir():return None
            path=self.path(doc,scope,n,owner,revision)
            if path is None or not path.is_file() or path.stat().st_size>6_000_000:return None
            record=json.loads(path.read_text(encoding="utf-8"))
            result=self._checked(record,n,key,text,scope,identity,revision)
            return (record,*result) if result else None
        except (OSError,ValueError,AttributeError,self.error):return None
    def overlay(self,doc,scope,n,key,text,identity):
        if not isinstance(identity,str) or not HEX64.fullmatch(identity):return None
        # Prefer verified v2 corrections. If one has not been produced, retain
        # the previous valid v1 clip; never discard it during a revision upgrade.
        found=self.read(doc,scope,n,key,text,identity,revision=REFRESH_REVISION_V2) or self.read(doc,scope,n,key,text,identity)
        if found is None:return None
        _,raw,timing,sentence=found
        return raw,timing,sentence
    def get_job(self,token):
        with self.lock:j=self.job
        if not isinstance(token,str) or not TOKEN.fullmatch(token) or not j or token!=j["token"] or j["owner"]!=self.owner() or time.monotonic()-j["last"]>3600:
            self.fail(409,"Refresh selection expired. Scan the book again.")
        j["last"]=time.monotonic()
        return j
    def preview(self,body):
        if not isinstance(body,dict) or set(body)-{"documentId","token","offset"}:self.fail(400,"Invalid refresh selection")
        offset=body.get("offset",0)
        if type(offset) is not int or offset<0:self.fail(400,"Invalid preview page")
        with self.operation():
            if offset==0 and not body.get("token"):
                doc=self.phone.doc_id(body.get("documentId"))
                plan,keys,voice=self.phone.plan(doc)
                rows={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
                scope=render_scope(doc,keys,rows,voice)
                if not scope:self.fail(409,"Book is not prepared")
                prepared_identity=plan.get("pronunciationRefreshIdentity")
                if not isinstance(prepared_identity,str) or not HEX64.fullmatch(prepared_identity):self.fail(409,"Selective refresh requires compatible local Kokoro Desktop support.")
                j={"token":secrets.token_urlsafe(24),"owner":self.owner(),"doc":doc,"scope":scope,"planId":plan["planId"],"planSignature":plan["planSignature"],
                    "keys":keys,"texts":rows,"offset":0,"identity":prepared_identity,"ordinals":set(),"last":time.monotonic(),"done":False}
                with self.lock:self.job=j
            else:
                j=self.get_job(body.get("token"))
                if j["doc"]!=body.get("documentId") or j["offset"]!=offset or j["done"]:self.fail(409,"Refresh preview changed")
            try:r=self.api("/documents/"+j["doc"]+"/playback/pronunciation-refresh",{"planId":j["planId"],"planSignature":j["planSignature"],"action":"preview","offset":offset})
            except self.error as e:
                if e.status in (404,405):self.fail(409,"Selective refresh requires a compatible OpenReader Desktop update.")
                raise
            if not isinstance(r,dict) or r.get("revision") not in REFRESH_REVISIONS or not isinstance(r.get("identity"),str) or not HEX64.fullmatch(r["identity"]) or r.get("count")!=len(j["keys"]):
                self.fail(409,"Refresh plan or pronunciation revision does not match")
            if j.get("revision",r["revision"])!=r["revision"]:self.fail(409,"Pronunciation revision changed during preview")
            j["revision"]=r["revision"]
            if j["identity"]!=r["identity"]:self.fail(409,"Book or voice changed during preview")
            ordinals=r.get("ordinals");next_offset=r.get("nextOffset")
            if not isinstance(ordinals,list) or len(ordinals)>256 or any(type(n) is not int or n not in j["keys"] for n in ordinals) or (next_offset is not None and (type(next_offset) is not int or not offset<next_offset<=len(j["keys"]))):
                self.fail(502,"Invalid pronunciation refresh preview")
            if j["owner"]!=self.owner():self.fail(409,"OpenReader authorization changed.")
            j["identity"]=r["identity"];j["ordinals"].update(ordinals);j["offset"]=next_offset;j["done"]=next_offset is None
            return {"token":j["token"],"renderScope":j["scope"],"revision":j["revision"],"count":r["count"],"ordinals":ordinals,"nextOffset":next_offset}
    def render(self,body):
        if not isinstance(body,dict) or not {"token","ordinal"}.issubset(body) or set(body)-{"token","ordinal","includeAudio"} or type(body.get("includeAudio",True)) is not bool:self.fail(400,"Invalid refresh request")
        with self.operation():
            j=self.get_job(body["token"]);n=body["ordinal"]
            if not j["done"] or type(n) is not int or n not in j["ordinals"]:self.fail(400,"Sentence was not selected by the completed preview")
            revision=j["revision"]
            # Reuse only records for the exact rule revision reported by the
            # Desktop. Mapped speech text may differ from raw sentence text,
            # so never infer v1 compatibility from a raw-text regex.
            found=self.read(j["doc"],j["scope"],n,j["keys"][n],j["texts"][n],j["identity"],j["owner"],revision)
            if found:
                record,raw,timing,sentence=found
            else:
                record=self.api("/documents/"+j["doc"]+"/playback/pronunciation-refresh",{"planId":j["planId"],"planSignature":j["planSignature"],"action":"render","identity":j["identity"],"ordinal":n})
                if not isinstance(record,dict):self.fail(502,"Invalid correction response")
                record={**record,"scope":j["scope"]}
                result=self._checked(record,n,j["keys"][n],j["texts"][n],j["scope"],j["identity"],revision)
                if result is None:self.fail(502,"Corrected audio or timings failed verification; original kept.")
                if j["owner"]!=self.owner():self.fail(409,"OpenReader authorization changed.")
                raw,timing,sentence=result
                path=self.path(j["doc"],j["scope"],n,j["owner"],revision)
                tmp=path.with_name(path.name+"."+secrets.token_hex(8)+".tmp")
                try:
                    path.parent.mkdir(parents=True,exist_ok=True)
                    import shutil
                    if shutil.disk_usage(path.parent).free < 128*1024*1024+len(raw)*2:self.fail(507,"PC storage is too low to safely save a correction.")
                    with tmp.open("w",encoding="utf-8") as out:
                        json.dump(record,out,ensure_ascii=False,separators=(",",":"));out.flush()
                        import os
                        os.fsync(out.fileno())
                    tmp.replace(path)
                except OSError:
                    self.fail(507,"PC could not safely save the corrected audio. Existing audio was kept; retry after checking storage.")
                finally:
                    try:tmp.unlink(missing_ok=True)
                    except OSError:pass
            return {"renderScope":j["scope"],"revision":revision,"ordinal":n,"textHash":record["textHash"],
                "audioHash":record["audioHash"],**({"audio":record["audio"],"wordTiming":timing} if body.get("includeAudio",True) else {})}

class PhoneStream:
    def __init__(self,api,api_error,doc_id,opener,read_json,save_json,state):
        self.api,self.error,self.doc_id,self.opener=api,api_error,doc_id,opener
        self.read_json,self.save_json,self.state=read_json,save_json,state
        self.lock=threading.RLock();self.session=None;self.text_cache=None;self.closing=0;self.refresh_cache=None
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
        s={"download":download,"end":download_end,"scope":scope,"refreshIdentity":plan.get("pronunciationRefreshIdentity"),"texts":text_rows,"token":secrets.token_urlsafe(24),"sid":sid,"doc":ident,"instance":s0["sessionInstanceId"],"path":f"/documents/{ident}/playback/sessions/{sid}","start":ordinal,"ordinal":ordinal,"keys":keys,"count":max(keys)+1,"url":url,"last":time.monotonic(),"lastSaved":0}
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
        corrected=self.refresh_cache.overlay(s["doc"],s["scope"],n,s["keys"].get(n),s["texts"].get(n),s.get("refreshIdentity")) if self.refresh_cache else None
        if corrected:
            raw,timing,sentence=corrected
            if with_cache:return raw,timing,s["scope"],sentence
            if with_timing:return raw,timing
            return raw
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
    LEASE_SECONDS=120
    RENDER_STALL_SECONDS=600
    EXPORT_STALL_SECONDS=900
    OBSERVATION_GAP_SECONDS=120
    FAILURE_STATES=frozenset(("failed","cancelled","stopped","usage_limited","interrupted"))
    COMPLETED_STATES=frozenset(("complete","ready"))
    PROGRESS_STATES=frozenset(("idle","preparing","queued","generating","complete","building","waiting","ready","none"))
    def __init__(self,phone,api,api_error,read_session,open_export,*,gate=None,ensure_available=None,clock=time.monotonic):
        self.phone,self.api,self.error=phone,api,api_error
        self.read_session,self.open_export=read_session,open_export
        self.lock=threading.RLock();self.job=None
        self.gate=gate if gate is not None else threading.RLock()
        self.ensure_available=ensure_available or (lambda:None)
        self.clock=clock
        self.activity_lock=threading.RLock();self.lease=None;self.requests={}
    # Lock order at admission: bridge gate -> activity_lock; release both
    # BEFORE taking the job lock. Job methods may call read_session (bridge
    # gate) while holding the job lock, so maintenance/voice must never take
    # that lock. An admitted request reserves its document through completion.
    def _live_lease(self,token=None):
        lease=self.lease
        if not lease or (token is not None and lease["token"]!=token):return False
        return lease["until"]>self.clock() or any(t==lease["token"] for _,t in self.requests.values())
    def busy(self,ident=None):
        with self.activity_lock:
            return (any(ident is None or d==ident for d,_ in self.requests.values()) or
                bool(self._live_lease() and (ident is None or self.lease["doc"]==ident)))
    @contextmanager
    def operation(self,*,ident=None,token=None):
        marker=object()
        with self.gate:
            self.ensure_available()
            with self.activity_lock:
                if token is not None or ident is None:
                    if not isinstance(token,str) or not TOKEN.fullmatch(token) or not self._live_lease(token):
                        self.fail(404,"Background transfer ended; resume the download.")
                    ident=self.lease["doc"]
                    self.lease["until"]=self.clock()+self.LEASE_SECONDS
                self.requests[marker]=(ident,token)
        try:
            yield
        finally:
            with self.activity_lock:
                self.requests.pop(marker,None)
                if token is not None and self.lease and self.lease["token"]==token:
                    self.lease["until"]=self.clock()+self.LEASE_SECONDS
    def _publish_lease(self,j):
        with self.activity_lock:
            self.lease={"token":j["token"],"doc":j["doc"],"until":self.clock()+self.LEASE_SECONDS}
    def _retire(self,j):
        # Called under the job lock. Retire only our local relay/temp file,
        # never cancel the OpenReader render or another upstream audiobook.
        if self.job is not j:return
        try:self.drop_group(j)
        finally:
            self.job=None
            with self.activity_lock:
                if self.lease and self.lease["token"]==j["token"]:self.lease=None
    def expire(self):
        with self.lock:
            j=self.job
            with self.activity_lock:
                expired=j is not None and not self._live_lease(j["token"])
            if expired:self._retire(j)
    def sweep(self):
        while True:
            time.sleep(5)
            try:self.expire()
            except OSError:pass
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
        with self.operation(ident=ident),self.lock:
            old=self.job
            if old:
                with self.activity_lock:leased=self._live_lease(old["token"])
                if leased and (old["doc"]!=ident or old["scope"]!=expected):
                    self.fail(423,"Another background book download is active. Pause it or wait for it to finish.")
            plan,keys,voice=self.phone.plan(ident)
            texts={x["ordinal"]:x.get("text","") for x in plan["segments"] if x.get("ordinal") in keys}
            scope=render_scope(ident,keys,texts,voice)
            if not scope or scope!=expected:self.fail(409,"The book or voice changed. Choose the download again.")
            count=max(keys)+1;self.phone.download_range(keys,0,count)
            old=self.job
            if old and old["doc"]==ident and old["scope"]==scope:
                with self.activity_lock:reuse=self._live_lease(old["token"])
                if reuse:
                    self._publish_lease(old)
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
            result=self.api(path,{**settings,"retrySkipped":True} if plan.get("pronunciationRefreshIdentity") else settings)
            aid=result.get("id","")
            if not isinstance(aid,str) or not SID.fullmatch(aid):self.fail(502,"Invalid audiobook job")
            if old:self.drop_group(old)
            self.job={"token":secrets.token_urlsafe(24),"doc":ident,"scope":scope,"count":count,"keys":keys,"texts":texts,
                "plan":plan,"refreshIdentity":plan.get("pronunciationRefreshIdentity"),"sid":"tts-export-document-"+match[1],"settings":settings,"path":path,"aid":aid,
                "groups":{},"artifacts":{},"file":None,"index":{},"loaded":-1,"rendered":0,"watches":{}}
            self._publish_lease(self.job)
            return {"token":self.job["token"],"renderScope":scope,"count":count}
    def group_for(self,j,segments,n):
        if not isinstance(segments,dict):return None
        chapters=segments.get("chapters")
        if not isinstance(chapters,list) or not chapters:return None
        if segments.get("plannedSegments")!=j["count"]:self.fail(409,"Export and playback plans differ.")
        cursor=0;selected=None
        for i,row in enumerate(chapters):
            if not isinstance(row,dict):self.fail(502,"Invalid audiobook chapter list")
            planned=row.get("plannedSegments")
            if row.get("index")!=i or type(planned) is not int or planned<=0:self.fail(502,"Invalid audiobook chapter list")
            end=cursor+planned
            if cursor<=n<end:selected=(i,cursor,end,row)
            cursor=end
        if cursor!=j["count"] or selected is None:self.fail(409,"Export chapter boundaries do not match the reading plan.")
        return selected
    def _terminal(self,j,message,status=409):
        self._retire(j)
        self.fail(status,message)
    @staticmethod
    def _state(row,field):
        value=row.get(field)
        state=value.get("state") if isinstance(value,dict) else None
        return state if isinstance(state,str) else None
    def _get_render(self,j,*args):
        try:return self.api(*args)
        except self.error as e:
            # Lost upstream jobs require a new background-start, not repeated
            # polling of the same now-invalid locally cached audiobook id.
            if e.status in (404,410):self._retire(j)
            raise
    @classmethod
    def _queued(cls,row,key):
        # Whole generation and chapter export are different operations.
        # OpenReader reports queued generation explicitly, while its artifact
        # "building" state includes both scheduled and running work. Never
        # exempt ambiguous building states from the active watchdog.
        generation=cls._state(row,"generation")
        artifact=cls._state(row,"artifact")
        if key=="whole":
            return generation=="queued" if generation is not None else row.get("status")=="queued"
        if artifact=="queued":
            return True
        if artifact=="waiting":
            retry=row.get("retryAfterMs")
            return type(retry) in (int,float) and math.isfinite(retry) and retry>0
        return artifact is None and row.get("status")=="queued" and generation not in ("generating","preparing")

    def _watch(self,j,key,row,count,timeout,message):
        now=self.clock()
        queued=self._queued(row,key)
        fraction=row.get("progress")
        if type(fraction) not in (int,float) or not math.isfinite(fraction) or not 0<=fraction<=1:fraction=0
        # Both published total and per-chapter completed counts may advance.
        # Counts/fraction are high-water marks; regressions and oscillation
        # cannot keep a stalled operation alive. Finite phase changes count
        # once each, including transition into artifact assembly.
        phases={(k,v) for k,v in (("job",row.get("status")),("generation",self._state(row,"generation")),
            ("artifact",self._state(row,"artifact"))) if isinstance(v,str) and v in self.PROGRESS_STATES}
        previous=j["watches"].get(key)
        if previous is None:
            j["watches"][key]={"count":count,"fraction":fraction,"phases":phases,"advanced":now,"seen":now,"queued":queued}
            return queued
        if count>previous["count"] or fraction>previous["fraction"] or phases-previous["phases"]:
            previous["advanced"]=now
        elif now-previous["seen"]>self.OBSERVATION_GAP_SECONDS:
            # Don't charge time not actually observed (for example while the
            # phone was saving a previously completed chapter).
            previous["advanced"]=now
        elif queued and previous["queued"]:
            # Do not charge a continuously observed queue wait against active
            # progress. Preserve prior active elapsed time across requeues.
            previous["advanced"]+=now-previous["seen"]
        elif previous["queued"] and not queued:
            # The prior interval was waiting; the first active poll starts
            # charging time again. Repeated state toggles do not reset it.
            previous["advanced"]+=now-previous["seen"]
        previous["seen"]=now;previous["queued"]=queued
        previous["count"]=max(count,previous["count"]);previous["fraction"]=max(fraction,previous["fraction"]);previous["phases"].update(phases)
        if not queued and now-previous["advanced"]>=timeout:self._terminal(j,message)
        return queued
    def ready(self,token,n):
        with self.operation(token=token),self.lock:
            j=self.current(token)
            if type(n) is not int or not 0<=n<j["count"]:self.fail(400,"Invalid background sentence")
            if any(start<=n<end for start,end,_ in j["groups"].values()):
                return {"ready":True,"rendered":j["rendered"],"count":j["count"]}
            whole=self._get_render(j,j["path"]+"/"+j["aid"])
            if not isinstance(whole,dict):self._terminal(j,"Invalid audiobook job response",502)
            segments=whole.get("segments")
            status=whole.get("status");generation=self._state(whole,"generation")
            if not isinstance(status,str):self._terminal(j,"Invalid audiobook job status",502)
            if status in self.FAILURE_STATES or generation in self.FAILURE_STATES:
                self._terminal(j,"OpenReader background rendering stopped. Resume the download.")
            try:group=self.group_for(j,segments,n)
            except self.error:
                self._retire(j)
                raise
            progress=segments.get("completedSegments",0) if isinstance(segments,dict) else 0
            rendered=max(0,min(j["count"],progress)) if type(progress) is int else 0
            j["rendered"]=rendered
            report={"ready":False,"rendered":rendered,"count":j["count"]}
            complete=status in self.COMPLETED_STATES or generation in self.COMPLETED_STATES
            if group is None:
                if complete:self._terminal(j,"OpenReader completed the export without a usable chapter plan. Resume the download.")
                report["queued"]=self._watch(j,"whole",whole,rendered,self.RENDER_STALL_SECONDS,
                    "OpenReader background rendering made no progress for 10 minutes. Resume the download.")
                return report
            i,start,end,g=group
            skipped=g.get("skippedSegments",0)
            if type(skipped) is int and skipped>0:self._terminal(j,"OpenReader skipped audio in this chapter. The book is not fully saved.")
            if g.get("completedSegments")!=end-start:
                if complete:self._terminal(j,"OpenReader completed the export with incomplete chapter audio. Resume the download.")
                # Some upstream versions expose per-chapter progress before
                # updating the whole-book total; either is genuine movement.
                chapters=segments["chapters"]
                chapter_progress=sum(min(r["plannedSegments"],max(0,r.get("completedSegments",0))) for r in chapters
                    if type(r.get("completedSegments")) is int)
                report["queued"]=self._watch(j,"whole",whole,max(rendered,chapter_progress),self.RENDER_STALL_SECONDS,
                    "OpenReader background rendering made no progress for 10 minutes. Resume the download.")
                return report
            artifact=j["artifacts"].get(i)
            if artifact is None:
                artifact=self._get_render(j,j["path"],{**j["settings"],"chapter":i})
            elif artifact.get("status")!="ready" and self._state(artifact,"artifact")!="ready":
                aid=artifact.get("id","")
                if not isinstance(aid,str) or not SID.fullmatch(aid):self._terminal(j,"Invalid chapter export job",502)
                artifact=self._get_render(j,j["path"]+"/"+aid)
            if not isinstance(artifact,dict):self._terminal(j,"Invalid chapter export response",502)
            j["artifacts"][i]=artifact
            artifact_state=self._state(artifact,"artifact")
            if not isinstance(artifact.get("status"),str):self._terminal(j,"Invalid chapter export status",502)
            if artifact.get("status") in self.FAILURE_STATES or artifact_state in ("failed","stale") or self._state(artifact,"generation") in self.FAILURE_STATES:
                self._terminal(j,"Chapter export did not finish. Resume the download.")
            if artifact.get("status")!="ready" and artifact_state!="ready":
                aid=artifact.get("id","")
                if not isinstance(aid,str) or not SID.fullmatch(aid):self._terminal(j,"Invalid chapter export job",502)
                report["queued"]=self._watch(j,("chapter",i),artifact,0,self.EXPORT_STALL_SECONDS,
                    "Chapter audio export made no progress for 15 minutes. Resume the download.")
                return report
            url=artifact.get("downloadUrl")
            if not isinstance(url,str) or not url.strip():self._terminal(j,"Chapter audio URL unavailable. Resume the download.",502)
            j["groups"][i]=(start,end,url)
            j["watches"].pop(("chapter",i),None)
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
    def _segment(self,token,n):
        with self.lock:
            j=self.current(token)
            corrected=getattr(self.phone,"refresh_cache",None)
            corrected=corrected.overlay(j["doc"],j["scope"],n,j["keys"].get(n),j["texts"].get(n),j.get("refreshIdentity")) if isinstance(corrected,PronunciationRefresh) else None
            if corrected:
                raw,timing,sentence=corrected
                return raw,timing,j["scope"],sentence
            match=next(((i,*g) for i,g in j["groups"].items() if g[0]<=n<g[1]),None)
            if match is None:self.fail(503,"Background chapter is still rendering.")
            i,start,end,url=match
            if j["loaded"]!=i:self.load_group(j,i,start,end,url)
            offset,length,timing=j["index"][n];j["file"].seek(offset)
            data=read_exact(j["file"],length)
            return data,timing,j["scope"],sentence_header(j["texts"].get(n))
    def segment(self,token,n):
        with self.operation(token=token):
            return self._segment(token,n)
    def relay(self,handler,token,n):
        # Cover the full HTTP relay, not only local chapter preparation. Bound
        # downstream socket inactivity so a vanished phone cannot keep an
        # in-flight maintenance reservation indefinitely.
        with self.operation(token=token):
            raw,timing,scope,text=self._segment(token,n)
            connection=getattr(handler,"connection",None)
            timeout=connection.gettimeout() if connection is not None else None
            try:
                if connection is not None:connection.settimeout(30)
                handler.send_response(200);handler.send_header("Content-Type","audio/mpeg");handler.send_header("Content-Length",str(len(raw)));handler.send_header("Cache-Control","no-store");handler.send_header("X-OpenReader-Render-Scope",scope)
                if timing:handler.send_header("X-OpenReader-Word-Timing",timing)
                if text:handler.send_header("X-OpenReader-Sentence",text)
                handler.end_headers();handler.wfile.write(raw)
            except OSError:pass
            finally:
                if connection is not None:
                    try:connection.settimeout(timeout)
                    except OSError:pass
    def stop(self,token):
        with self.lock:
            j=self.current(token);self._retire(j)
        # The requested OpenReader whole-book generation continues; the
        # same cached export can be resumed later without rendering twice.
        return {"stopped":True}
