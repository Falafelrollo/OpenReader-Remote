from pathlib import Path
import os, subprocess, zipfile, secrets, hashlib, sys, shutil, re
root=Path(__file__).resolve().parent
tools=root/"toolchain"
jdk=next(tools.glob("jdk/*/bin/javac.exe")).parent
buildtools=next(tools.glob("build-tools/*/aapt2.exe")).parent
androidjar=next(tools.glob("platform/*/android.jar"))
src=root/"android"
work=src/"build"
work.mkdir(exist_ok=True)
classes=work/"classes";classes.mkdir(exist_ok=True)
dex=work/"dex";dex.mkdir(exist_ok=True)
# Remove stale generated classes/dex when source classes are renamed or removed.
for f in list(classes.rglob("*.class"))+list(dex.glob("classes*.dex")):
    if f.resolve().is_relative_to(work.resolve()): f.unlink()
def run(*a,secret=False):
    a=[str(x) for x in a]
    print("Running",Path(a[0]).name,flush=True)
    subprocess.run(a,check=True)
# Embed release history in the signed APK. These generated resources stay
# under the ignored build directory; the tracked CHANGELOG is the source.
minimum=re.search(r'^BRIDGE_VERSION\s*=\s*["\']([0-9]{1,6}(?:\.[0-9]{1,6}){1,2})["\']', (root/"bridge.py").read_text(encoding="utf-8"),re.M)
if not minimum: raise RuntimeError("Could not read the required PC bridge version")
generated=work/"generated-res"/"raw"
generated.mkdir(parents=True,exist_ok=True)
(generated/"release_notes.txt").write_text(minimum.group(1)+"\n"+(root/"CHANGELOG.md").read_text(encoding="utf-8"),encoding="utf-8")
run(buildtools/"aapt2.exe","compile","--dir",src/"res","-o",work/"resources.zip")
run(buildtools/"aapt2.exe","compile","--dir",generated.parent,"-o",work/"generated-resources.zip")
run(buildtools/"aapt2.exe","link","-I",androidjar,"--manifest",src/"AndroidManifest.xml","-o",work/"unsigned.apk",work/"resources.zip",work/"generated-resources.zip")
run(jdk/"javac.exe","-encoding","UTF-8","-source","8","-target","8","-classpath",androidjar,"-d",classes,*list((src/"src").rglob("*.java")))
run(jdk/"java.exe","-cp",buildtools/"lib"/"d8.jar","com.android.tools.r8.D8","--min-api","26","--lib",androidjar,"--output",dex,*list(classes.rglob("*.class")))
with zipfile.ZipFile(work/"unsigned.apk","a",compression=zipfile.ZIP_DEFLATED) as z:
    for f in dex.glob("classes*.dex"):z.write(f,f.name)
    for name in ("LICENSE","NOTICE"):z.write(root/name,"META-INF/"+name)
run(buildtools/"zipalign.exe","-f","-p","4",work/"unsigned.apk",work/"aligned.apk")
sign=Path(os.environ["LOCALAPPDATA"])/"OpenReaderRemote"/"signing"
sign.mkdir(parents=True,exist_ok=True)
keystore=sign/"release.p12";password_file=sign/"password.txt"
if not keystore.exists():
    password=secrets.token_urlsafe(32)
    password_file.write_text(password,encoding="utf-8")
    run(jdk/"keytool.exe","-genkeypair","-keystore",keystore,"-storetype","PKCS12","-alias","remote","-keyalg","RSA","-keysize","3072","-validity","10000","-dname","CN=OpenReader Remote Local Build","-storepass",password,"-keypass",password)
else:password=password_file.read_text().strip()
env=os.environ.copy();env["OR_SIGNING_PASSWORD"]=password
apk=root/"OpenReader Remote.apk"
signer=[str(jdk/"java.exe"),"-jar",str(buildtools/"lib"/"apksigner.jar")]
subprocess.run(signer+["sign","--ks",str(keystore),"--ks-key-alias","remote","--ks-pass","env:OR_SIGNING_PASSWORD","--key-pass","env:OR_SIGNING_PASSWORD","--out",str(apk),str(work/"aligned.apk")],check=True,env=env)
run(*signer,"verify","--verbose","--print-certs",apk)
run(buildtools/"aapt2.exe","dump","badging",apk)
with zipfile.ZipFile(apk) as z:
    assert z.testzip() is None and "classes.dex" in z.namelist()
    for name in ("LICENSE","NOTICE"):assert z.read("META-INF/"+name)==(root/name).read_bytes()
print("APK_READY",apk,apk.stat().st_size,"SHA256",hashlib.sha256(apk.read_bytes()).hexdigest(),flush=True)

