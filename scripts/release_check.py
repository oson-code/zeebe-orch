"""Checks installed artifacts against the rules of Maven Central: files, metadata and dependencies."""
import pathlib
import sys
import xml.etree.ElementTree as ET
import zipfile

NS = "{http://maven.apache.org/POM/4.0.0}"
REQUIRED = ["name", "description", "url", "licenses", "developers", "scm"]
root, signed = pathlib.Path(sys.argv[1]), len(sys.argv) > 2 and sys.argv[2] == "signed"
problems, claimed = [], set()

for folder in sorted(path.parent for path in root.glob("*/*/*.pom")):
    artifact, version = folder.parent.name, folder.name
    pom = ET.parse(folder / f"{artifact}-{version}.pom").getroot()
    for name in REQUIRED:
        if pom.find(NS + name) is None:
            problems.append(f"{artifact}: no <{name}>")
    claimed.update(licence.text or "" for licence in pom.findall(f"{NS}licenses/{NS}license/{NS}name"))
    if pom.find(NS + "parent") is not None:
        problems.append(f"{artifact}: its pom needs a parent")
    for dependency in pom.iter(NS + "dependency"):
        name = dependency.findtext(NS + "artifactId")
        if not dependency.findtext(NS + "version") or "${" in dependency.findtext(NS + "version"):
            problems.append(f"{artifact}: {name} has no version")
        if dependency.findtext(NS + "scope") == "test":
            problems.append(f"{artifact}: lists the test dependency {name}")
    files = [f"{artifact}-{version}.pom"]
    if pom.findtext(NS + "packaging", "jar") == "jar":
        files += [f"{artifact}-{version}{kind}.jar" for kind in ("", "-sources", "-javadoc")]
    for file in files:
        if not (folder / file).exists():
            problems.append(f"{artifact}: {file} is missing")
        elif file.endswith(".jar") and len(zipfile.ZipFile(folder / file).namelist()) < 4:
            problems.append(f"{artifact}: {file} is empty")
        if signed and not (folder / f"{file}.asc").exists():
            problems.append(f"{artifact}: {file} is not signed")
    print(f"ok   {artifact} {version}: {', '.join(d.findtext(NS + 'artifactId') + ('?' if d.findtext(NS + 'optional') == 'true' else '') for d in pom.findall(NS + 'dependencies/' + NS + 'dependency'))}")

print(f"files are {'signed' if signed else 'not signed in this check'}")
if len(claimed) == 1 and claimed != {""}:
    print(f"ok   licence: {claimed.pop()}")
else:
    problems.append(f"the files claim different licences: {sorted(claimed)}")
for problem in problems:
    print("FAIL", problem)
sys.exit(1 if problems else 0)
