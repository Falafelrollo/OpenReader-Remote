"""Build the Windows x64 bridge setup wizard with a checksum-pinned Python runtime."""
import argparse, ast, hashlib, pathlib, os, re, shutil, subprocess, urllib.request, zipfile

ROOT=pathlib.Path(__file__).resolve().parent
BUILD=ROOT/"android"/"build"/"windows-setup"
PYTHON_NAME="python-3.13.16-embed-amd64.zip"
PYTHON_URL="https://www.python.org/ftp/python/3.13.16/"+PYTHON_NAME
PYTHON_SHA="97dae5274cc54867065e8d5a3226e48c35017ed332a0fdb0e27d5b5821961297"
FILES=("bridge.py","phone_stream.py","update_channel.py")
def bridge_identity(source):
    """Read literal package metadata without importing or executing the bridge."""
    fields = {"BRIDGE_VERSION": [], "BRIDGE_VERSION_CODE": []}
    for node in ast.parse(source).body:
        if isinstance(node, ast.Assign):
            for target in node.targets:
                if isinstance(target, ast.Name) and target.id in fields:
                    fields[target.id].append(ast.literal_eval(node.value))
    if any(len(values) != 1 for values in fields.values()):
        raise ValueError("Bridge version metadata must be assigned exactly once")
    version, code = (fields[name][0] for name in fields)
    if not isinstance(version, str) or not re.fullmatch(r"[1-9][0-9]{0,2}\.(0|[1-9][0-9]{0,3})", version):
        raise ValueError("Invalid bridge version")
    if type(code) is not int or not 26 <= code <= 2**31-1:
        raise ValueError("Invalid bridge version code")
    return version, code

def identity_source(source):
    version, code = bridge_identity(source)
    return ('namespace OpenReaderRemote { static partial class Setup {\n'
            f'    const string BridgeVersion="{version}";\n'
            f'    const int BridgeCode={code};\n'
            '} }\n')

def runtime():
    BUILD.mkdir(parents=True,exist_ok=True)
    target=BUILD/PYTHON_NAME
    if not target.is_file():
        temp=target.with_suffix(".download")
        with urllib.request.urlopen(PYTHON_URL,timeout=60) as response, temp.open("wb") as out:
            shutil.copyfileobj(response,out)
        if hashlib.sha256(temp.read_bytes()).hexdigest()!=PYTHON_SHA:raise SystemExit("Python download checksum mismatch")
        temp.replace(target)
    if hashlib.sha256(target.read_bytes()).hexdigest()!=PYTHON_SHA:raise SystemExit("Python runtime checksum mismatch")
    return target
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--self-test",action="store_true",help="Run isolated EXE smoke tests after compilation")
    args=parser.parse_args()
    if os.name!="nt":raise SystemExit("Build on Windows x64")
    # Compile identity from the exact bytes that go into the embedded ZIP.
    bridge_bytes=(ROOT/"bridge.py").read_bytes()
    BUILD.mkdir(parents=True,exist_ok=True)
    identity=BUILD/"BridgeIdentity.g.cs"
    identity.write_text(identity_source(bridge_bytes.decode("utf-8")),encoding="utf-8")
    archive=BUILD/"payload.zip"
    with zipfile.ZipFile(runtime()) as inp,zipfile.ZipFile(archive,"w",compression=zipfile.ZIP_DEFLATED,compresslevel=6) as out:
        for entry in inp.infolist():
            if entry.is_dir():continue
            if "/" in entry.filename or "\\" in entry.filename:raise SystemExit("Unexpected Python archive structure")
            out.writestr("python/"+entry.filename,inp.read(entry))
        out.writestr("bridge.py",bridge_bytes)
        for name in FILES[1:]+("LICENSE","NOTICE"):out.write(ROOT/name,name)
    csc=pathlib.Path(os.environ["WINDIR"])/"Microsoft.NET"/"Framework64"/"v4.0.30319"/"csc.exe"
    if not csc.is_file():raise SystemExit("Microsoft .NET Framework 4.x compiler is required.")
    exe=BUILD/"OpenReader-Remote-Setup.exe"
    subprocess.run([str(csc),"/nologo","/optimize+","/target:winexe","/platform:x64",
        "/reference:System.Windows.Forms.dll","/reference:System.Drawing.dll","/reference:System.IO.Compression.dll","/reference:System.Web.Extensions.dll",
        "/resource:"+str(archive)+",OpenReaderRemote.Payload","/out:"+str(exe),*[str(ROOT/"windows"/name) for name in ("SetupWizard.cs","BridgeManager.cs","BridgeReleaseKey.cs")],str(identity)],check=True)
    if args.self_test:
        subprocess.run([str(exe),"--self-test"],check=True,timeout=90)
        print("Isolated installer + manager self-tests passed")
    print("SETUP_READY",exe,exe.stat().st_size,"SHA256",hashlib.sha256(exe.read_bytes()).hexdigest())
if __name__=="__main__":main()
