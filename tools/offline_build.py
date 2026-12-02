"""Compile and package a 26.3 unobfuscated Fabric mod using a cached Java classpath."""
import argparse
import io
import json
import os
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path

project = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("jdk", type=Path)
parser.add_argument("classpath_json", type=Path)
options = parser.parse_args()
classpath = [str(Path(p).resolve()) for p in json.loads(options.classpath_json.read_text(encoding="utf-8-sig"))]
assert all(Path(p).is_file() for p in classpath)
version = "1.4.0+26.3"
dest = project / "build/libs" / f"apex-duet-fabric-{version}.jar"
dest.parent.mkdir(parents=True, exist_ok=True)
with tempfile.TemporaryDirectory(prefix="duet-java-") as temporary:
    stage = Path(temporary)
    classes = stage / "classes"
    sources=sorted((project/"src").glob("*/java/**/*.java"))
    (stage/"cp").write_text(os.pathsep.join(classpath),encoding="utf-8")
    (stage/"sources").write_text("\n".join(map(str,sources)),encoding="utf-8")
    compiled=subprocess.check_output([str(options.jdk/"bin/java"),"-Dfile.encoding=UTF-8",
            str(project/"tools/CompileBundle.java"),str(stage/"cp"),str(stage/"sources")])
    with zipfile.ZipFile(io.BytesIO(compiled)) as bytecode:bytecode.extractall(classes)
    target=stage/"candidate.jar"
    with zipfile.ZipFile(target,"w",zipfile.ZIP_DEFLATED) as jar:
        jar.writestr("META-INF/MANIFEST.MF","Manifest-Version: 1.0\r\nFabric-Mapping-Namespace: official\r\n\r\n")
        for root in [classes,project/"src/main/resources"]:
            for path in sorted(root.rglob("*")):
                if not path.is_file():continue
                content=path.read_bytes()
                if path.name=="fabric.mod.json":content=content.replace(b"${version}",version.encode())
                jar.writestr(path.relative_to(root).as_posix(),content)
    with zipfile.ZipFile(target) as jar:
        assert jar.testzip() is None
        for name in jar.namelist():
            if name.endswith(".json"):json.loads(jar.read(name))
    staged=dest.with_suffix(".jar.tmp")
    shutil.copyfile(target,staged)
    staged.replace(dest)
print(dest)
