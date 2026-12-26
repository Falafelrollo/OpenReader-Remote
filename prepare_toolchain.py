from pathlib import Path
import urllib.request, hashlib, re, zipfile, xml.etree.ElementTree as ET, sys
root=Path(__file__).resolve().parent
tools=root/"toolchain"; tools.mkdir(exist_ok=True)
def get(url,path,sha=None,alg="sha256"):
    if not path.exists():
        print("Downloading",path.name,flush=True)
        with urllib.request.urlopen(url,timeout=60) as r,path.open("wb") as w:
            while True:
                b=r.read(1024*1024)
                if not b: break
                w.write(b)
    if sha:
        h=hashlib.new(alg)
        with path.open("rb") as f:
            for b in iter(lambda:f.read(1024*1024),b""): h.update(b)
        if h.hexdigest().lower()!=sha.lower(): raise RuntimeError("checksum mismatch: "+path.name)
    print("Verified",path.name,flush=True)
def extract(archive,dest):
    dest.mkdir(exist_ok=True)
    with zipfile.ZipFile(archive) as z:
        for i in z.infolist():
            if not (dest/i.filename).resolve().is_relative_to(dest.resolve()): raise RuntimeError("unsafe archive")
        z.extractall(dest)
jdk_url="https://aka.ms/download-jdk/microsoft-jdk-17.0.21.1-1-windows-x64.zip"
try:
    sha=re.search(r"[a-fA-F0-9]{64}",urllib.request.urlopen(jdk_url+".sha256sum.txt",timeout=30).read().decode()).group()
    get(jdk_url,tools/"jdk.zip",sha)
    extract(tools/"jdk.zip",tools/"jdk")
except Exception as e:
    print("JDK error:",repr(e),flush=True);raise
repo="https://dl.google.com/android/repository/"
data=urllib.request.urlopen(repo+"repository2-1.xml",timeout=60).read()
xml=ET.fromstring(data)
for name,folder in [("platforms;android-35","platform"),("build-tools;35.0.0","build-tools")]:
    pkg=next(p for p in xml.iter() if p.tag.split("}")[-1]=="remotePackage" and p.get("path")==name)
    archives=pkg.find("archives")
    choices=[a for a in archives.findall("archive") if a.findtext("host-os") in (None,"windows")]
    a=choices[0].find("complete")
    url=a.findtext("url"); check=a.find("checksum"); sha=check.text.strip(); alg=check.get("type") or ("sha1" if len(sha)==40 else "sha256")
    archive=tools/Path(url).name
    get(urllib.parse.urljoin(repo,url),archive,sha,alg)
    extract(archive,tools/folder)
print("TOOLCHAIN_READY",flush=True)

