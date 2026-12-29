"""Build and exercise the production formation-name reader with typed fixtures.

Run with Python 3 and a C++17 compiler in PATH. An MSVC Developer Command
Prompt works on Windows. This test needs no Android device or personal data.
"""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
foundation = root / "third_party/virtualapp-upstream/lib/src/main/jni/Foundation"
source = (foundation / "LimbusAutomationFormations.inc").read_text(encoding="utf-8")
body = source[source.index("void *formation_tags("):source.index("std::string formation_names=")]
compiler = os.getenv("CXX") or shutil.which("cl.exe") or shutil.which("c++")
if not compiler:
    raise SystemExit("Set CXX to a C++17 compiler.")

with tempfile.TemporaryDirectory(prefix="formation-names-") as scratch:
    directory=Path(scratch)
    (directory / "formation-read.inc").write_text(body, encoding="utf-8")
    name="test.exe" if os.name=="nt" else "test"
    target=directory/name
    fixture=Path(__file__).with_name("native-formation-names-tests.cpp").resolve()
    if Path(compiler).name.lower() in {"cl.exe","cl"}:
        args=["/nologo","/std:c++17","/EHsc","/utf-8","/I"+scratch,str(fixture),"/Fe:"+str(target)]
    else:
        args=["-std=c++17","-I",scratch,str(fixture),"-o",str(target)]
    subprocess.run([compiler,*args],cwd=directory,check=True)
    subprocess.run([str(target)],cwd=directory,check=True)
