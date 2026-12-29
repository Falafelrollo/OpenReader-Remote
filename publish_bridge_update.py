"""Prepare an official signed bridge bundle and its authenticated GitHub channel.

Only the maintainer's existing signing certificate can sign a compatible update.
No signing material, private credentials, books, logs or runtime are in the ZIP.
"""
from pathlib import Path
import base64, hashlib, io, json, os, re, subprocess, tempfile, zipfile

ROOT=Path(__file__).resolve().parent
RELEASE=ROOT/"android"/"build"/"release"
FILES=("bridge.py","phone_stream.py","update_channel.py")
GIT=["git","-c","safe.directory="+ROOT.as_posix()]
CERT_PATTERN=r'CertificateBase64\s*=\s*"([A-Za-z0-9+/=]+)"'
def revision():
    def git(*args):return subprocess.check_output(GIT+list(args),cwd=ROOT,text=True).strip()
    if git("status","--porcelain"):raise SystemExit("Commit/synchronize the source first.")
    head=git("rev-parse","HEAD")
    if git("rev-parse","refs/remotes/origin/main")!=head:raise SystemExit("Synchronize with origin/main.")
    return head

def package():
    output=io.BytesIO()
    with zipfile.ZipFile(output,"w",compression=zipfile.ZIP_DEFLATED) as z:
        for name in FILES:
            item=zipfile.ZipInfo(name,date_time=(2020,1,1,0,0,0))
            item.compress_type=zipfile.ZIP_DEFLATED
            z.writestr(item,(ROOT/name).read_bytes())
    return output.getvalue()

def sign(payload,cert):
    # Load the existing local P12 without passing its password on the command line.
    # Return only a public signature, then verify it using the pinned certificate.
    cert_digest=hashlib.sha256(cert).hexdigest()
    with tempfile.TemporaryDirectory(dir=RELEASE,prefix="sign-") as temp:
        path=Path(temp)/"payload.json"
        path.write_bytes(payload)
        env=os.environ.copy()
        env["OR_BRIDGE_PAYLOAD"]=str(path)
        env["OR_BRIDGE_CERT_DIGEST"]=cert_digest
        command=r"""
$ErrorActionPreference='Stop'
$folder=Join-Path $env:LOCALAPPDATA 'OpenReaderRemote\signing'
$password=[IO.File]::ReadAllText((Join-Path $folder 'password.txt')).Trim()
$cert=[System.Security.Cryptography.X509Certificates.X509Certificate2]::new((Join-Path $folder 'release.p12'),$password,[System.Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet)
try {
    $hasher=[System.Security.Cryptography.SHA256]::Create()
    $digest=([BitConverter]::ToString($hasher.ComputeHash($cert.RawData))).Replace('-','').ToLowerInvariant()
    if($digest -ne $env:OR_BRIDGE_CERT_DIGEST){throw 'Pinned release certificate mismatch'}
    $data=[IO.File]::ReadAllBytes($env:OR_BRIDGE_PAYLOAD)
    $private=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($cert)
    $public=[System.Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($cert)
    $alg=[System.Security.Cryptography.HashAlgorithmName]::SHA256
    $pad=[System.Security.Cryptography.RSASignaturePadding]::Pkcs1
    $signature=$private.SignData($data,$alg,$pad)
    if(-not $public.VerifyData($data,$signature,$alg,$pad)){throw 'Signature verification failed'}
    $bad=[byte[]]$data.Clone();$bad[0]=$bad[0] -bxor 1
    if($public.VerifyData($bad,$signature,$alg,$pad)){throw 'Tamper verification failed'}
    [Convert]::ToBase64String($signature)
} finally {
    if($private){$private.Dispose()}
    if($public){$public.Dispose()}
    $cert.Dispose()
    Remove-Variable password -ErrorAction SilentlyContinue
}
"""
        signature=subprocess.check_output([str(Path(os.environ["WINDIR"])/"System32"/"WindowsPowerShell"/"v1.0"/"powershell.exe"),"-NoProfile","-NonInteractive","-Command",command],env=env,text=True).strip()
        base64.b64decode(signature,validate=True)
        return signature

def main():
    if os.name!="nt":raise SystemExit("Official bridge packages are signed on the maintainer's Windows machine.")
    head=revision()
    source=(ROOT/"bridge.py").read_text(encoding="utf-8")
    version=re.search(r'^BRIDGE_VERSION = "([0-9]{1,3}\.[0-9]{1,3}(?:\.[0-9]{1,3})?)"$',source,re.M)[1]
    code=int(re.search(r'^BRIDGE_VERSION_CODE = ([0-9]+)$',source,re.M)[1])
    manifest=(ROOT/"android"/"AndroidManifest.xml").read_text(encoding="utf-8")
    assert re.search(r'android:versionName="([^"]+)"',manifest)[1]==version
    assert code>0
    certificate=base64.b64decode(re.search(CERT_PATTERN,(ROOT/"windows"/"BridgeReleaseKey.cs").read_text(encoding="utf-8"))[1],validate=True)
    data=package()
    if not 0<len(data)<=1024*1024:raise SystemExit("Bridge package outside size limit.")
    detail={"version":version,"versionCode":code,"sha256":hashlib.sha256(data).hexdigest(),"size":len(data),"tag":"v"+version}
    payload=json.dumps(detail,separators=(",",":"),sort_keys=True).encode("utf-8")
    RELEASE.mkdir(parents=True,exist_ok=True)
    envelope={"payload":base64.b64encode(payload).decode("ascii"),"signature":sign(payload,certificate)}
    if revision()!=head:raise SystemExit("Source changed during signing.")
    (RELEASE/"OpenReader-Bridge.zip").write_bytes(data)
    # The signed update ZIP must keep its exact three-file compatibility contract.
    # Distribute the license and notice as companion assets.
    for name in ("LICENSE","NOTICE"):(RELEASE/name).write_bytes((ROOT/name).read_bytes())
    (RELEASE/"bridge-channel.json").write_text(json.dumps(envelope,separators=(",",":")),encoding="utf-8")
    print("BRIDGE_RELEASE_PREPARED",version,code,head,detail["sha256"],detail["size"])
if __name__=="__main__":main()
