"""Build a synchronized Git revision and prepare two GitHub release assets."""
import hashlib, json, os, re, subprocess, sys, tempfile
from pathlib import Path
from update_channel import latest, MAX_APK, PACKAGE, VERSION

ROOT=Path(__file__).resolve().parent
STATE=Path(os.environ.get("LOCALAPPDATA",str(Path.home())))/"OpenReaderRemote"/"updates"
GIT=["git","-c","safe.directory="+ROOT.as_posix()]
def git(*args):
    return subprocess.check_output(GIT+list(args),cwd=ROOT,text=True).strip()
def clean_revision():
    if git("status","--porcelain"):
        raise SystemExit("Commit/synchronize all source changes before publishing.")
    head=git("rev-parse","HEAD")
    if git("rev-parse","refs/remotes/origin/main")!=head:
        raise SystemExit("Synchronize with origin/main before publishing.")
    return head
def atomic_write(path,data):
    with tempfile.NamedTemporaryFile(dir=path.parent,delete=False) as f:
        temp=Path(f.name);f.write(data);f.flush();os.fsync(f.fileno())
    try: os.replace(temp,path)
    finally:
        if temp.exists(): temp.unlink()
def main():
    import argparse
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--legacy-bridge",action="store_true",help="Also publish to the old authenticated PC update channel.")
    args=parser.parse_args()
    commit=clean_revision()
    subprocess.run([sys.executable,"-B",str(ROOT/"build_apk.py")],cwd=ROOT,check=True)
    if clean_revision()!=commit: raise SystemExit("Source changed during build.")
    aapt=next((ROOT/"toolchain").glob("build-tools/*/aapt2.exe"))
    apk=ROOT/"OpenReader Remote.apk"
    output=subprocess.check_output([str(aapt),"dump","badging",str(apk)],text=True)
    m=re.search(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",output)
    if not m or m[1]!=PACKAGE or not VERSION.fullmatch(m[3]): raise SystemExit("Unexpected APK package/version.")
    data=apk.read_bytes()
    if not 1<=len(data)<=MAX_APK: raise SystemExit("APK too large.")
    digest=hashlib.sha256(data).hexdigest()
    meta={"package":PACKAGE,"versionCode":int(m[2]),"versionName":m[3],"sha256":digest,"size":len(data),"commit":commit}
    release=ROOT/"android"/"build"/"release"
    release.mkdir(parents=True,exist_ok=True)
    atomic_write(release/"OpenReader-Remote.apk",data)
    atomic_write(release/"update.json",json.dumps(meta).encode("utf-8"))
    if args.legacy_bridge:
        STATE.mkdir(parents=True,exist_ok=True)
        old=latest(STATE)
        if old.get("available") and old["versionCode"]>=meta["versionCode"] and old["sha256"]!=digest:
            raise SystemExit("Version code must increase for a new legacy bridge release.")
        atomic_write(STATE/(digest+".apk"),data)
        atomic_write(STATE/"latest.json",json.dumps(meta).encode("utf-8"))
    print("RELEASE_PREPARED",meta["versionName"],meta["versionCode"],commit,digest)
if __name__=="__main__":main()
