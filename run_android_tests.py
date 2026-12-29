"""JVM-only Android policy/cache regressions, without SDK, APK signing or device."""
from pathlib import Path
import os, subprocess, tempfile
ROOT=Path(__file__).resolve().parent
def java(name):
    exe=name+(".exe" if os.name=="nt" else "")
    home=os.environ.get("JAVA_HOME")
    if home and (Path(home)/"bin"/exe).is_file():return str(Path(home)/"bin"/exe)
    bundled=list((ROOT/"toolchain"/"jdk").glob("*/bin/"+exe))
    return str(bundled[0]) if bundled else name
def main():
    source=ROOT/"android"/"src"
    tests=sorted((ROOT/"android"/"test").glob("*Test.java"))
    if not tests:raise RuntimeError("No Android unit tests")
    with tempfile.TemporaryDirectory(prefix="openreader-java-") as directory:
        subprocess.run([java("javac"),"-encoding","UTF-8","-source","8","-target","8","-sourcepath",str(source),"-d",directory,*map(str,tests)],check=True)
        for test in tests:subprocess.run([java("java"),"-cp",directory,"de.rollo.openreaderremote."+test.stem],check=True)
    print(f"{len(tests)} Android JVM test programs passed")
if __name__=="__main__":main()
