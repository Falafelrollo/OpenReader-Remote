"""Read-only, paired distribution of locally signed, explicitly published APKs."""
import hashlib, json, re
from pathlib import Path

MAX_APK=32*1024*1024
DIGEST=re.compile(r"[a-f0-9]{64}\Z")
COMMIT=re.compile(r"[a-f0-9]{40}\Z")
VERSION=re.compile(r"[0-9]+(?:\.[0-9]+){1,3}\Z")
PACKAGE="de.rollo.openreaderremote"

class UpdateError(Exception):
    pass

def latest(root: Path):
    path=root/"latest.json"
    if not path.is_file():
        return {"available":False}
    try:
        if path.stat().st_size>4096: raise ValueError()
        m=json.loads(path.read_text(encoding="utf-8"))
        if (m.get("package")!=PACKAGE or type(m.get("versionCode")) is not int
            or not 1<=m["versionCode"]<=2100000000
            or not isinstance(m.get("versionName"),str) or not VERSION.fullmatch(m["versionName"])
            or not isinstance(m.get("sha256"),str) or not DIGEST.fullmatch(m["sha256"])
            or not isinstance(m.get("commit"),str) or not COMMIT.fullmatch(m["commit"])
            or type(m.get("size")) is not int or not 1<=m["size"]<=MAX_APK):
            raise ValueError()
        apk=root/(m["sha256"]+".apk")
        if not apk.is_file() or apk.stat().st_size!=m["size"]: raise ValueError()
        return {k:m[k] for k in ("package","versionCode","versionName","sha256","commit","size")} | {"available":True}
    except (OSError,ValueError,TypeError,AttributeError,KeyError):
        raise UpdateError("Published update is invalid") from None

def payload(root: Path, digest: str):
    if not DIGEST.fullmatch(digest): raise FileNotFoundError()
    m=latest(root)
    if not m.get("available") or m["sha256"]!=digest: raise FileNotFoundError()
    with (root/(digest+".apk")).open("rb") as f: data=f.read(MAX_APK+1)
    if len(data)!=m["size"] or hashlib.sha256(data).hexdigest()!=digest:
        raise UpdateError("Published APK failed integrity check")
    return data
