"""Validate release inputs and the exact JAR contract used by Lattice's updater (stdlib only)."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import zipfile

REPOSITORY = "PolyAnthi/ae2-lattice"
VERSION = re.compile(r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)")


def metadata(root, tag=""):
    properties = dict(line.split("=", 1) for line in
                      (root / "gradle.properties").read_text(encoding="utf-8").splitlines()
                      if "=" in line and not line.lstrip().startswith("#"))
    version = properties["mod_version"].strip()
    if not VERSION.fullmatch(version):
        raise ValueError("mod_version must be a stable numeric version, e.g. 1.0.5")
    if properties["minecraft_version"].strip() != "1.20.1" or properties["mod_id"].strip() != "ae2lattice":
        raise ValueError("This release workflow packages ae2lattice for Minecraft 1.20.1 only")
    expected = "v" + version
    if tag and tag != expected:
        raise ValueError(f"Tag {tag!r} does not match mod_version; expected {expected}")
    changelog = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    sections = list(re.finditer(r"^## ([^\r\n]+)\r?$", changelog, re.MULTILINE))
    if not sections or sections[0].group(1).strip() != version:
        raise ValueError(f"The first CHANGELOG.md section must be '## {version}'")
    end = sections[1].start() if len(sections) > 1 else len(changelog)
    notes = changelog[sections[0].end():end].strip()
    if not notes:
        raise ValueError(f"CHANGELOG.md has no release notes for {version}")
    return version, expected, f"build/libs/ae2lattice-1.20.1-{version}.jar", notes


def check_git(root, tag):
    existing = subprocess.run(["git", "rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}"],
                              cwd=root, capture_output=True, text=True)
    if existing.returncode == 0:
        head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=root, text=True).strip()
        if existing.stdout.strip() != head:
            raise ValueError(f"Tag {tag} already points to another commit; choose a new patch version")


def verify_jar(root, filename, version):
    path = root / filename
    with zipfile.ZipFile(path) as jar:
        # Unfold manifest continuation lines, including CRLF-encoded manifests.
        manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8").replace("\r\n", "\n").replace("\n ", "")
        attrs = dict(line.split(": ", 1) for line in manifest.splitlines() if ": " in line)
        required = {
            "Specification-Title": "ae2lattice", "Implementation-Version": version,
            "Lattice-Update-Repository": REPOSITORY, "Lattice-Minecraft": "1.20.1",
            "Lattice-Loader": "forge", "Lattice-Base-Protocol": "9", "Lattice-Update-Format": "1",
        }
        for key, expected in required.items():
            if attrs.get(key) != expected:
                raise ValueError(f"Invalid JAR manifest: {key} must be {expected!r}")
        mods = jar.read("META-INF/mods.toml").decode("utf-8")
        if not re.search(r'^version\s*=\s*"' + re.escape(version) + r'"\s*$', mods, re.MULTILINE):
            raise ValueError("mods.toml version does not match mod_version")
        if "dev/ae2lattice/Lattice.class" not in jar.namelist():
            raise ValueError("Release JAR has no Lattice entry point")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    checksum = path.with_suffix(path.suffix + ".sha256")
    contents = f"{digest}  {path.name}\n"
    if checksum.exists() and checksum.read_text(encoding="utf-8") != contents:
        raise ValueError("Release artifact checksum does not match the packaged JAR")
    with checksum.open("w", encoding="utf-8", newline="\n") as output:
        output.write(contents)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["prepare", "verify"])
    parser.add_argument("--tag", default="")
    parser.add_argument("--check-git", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    version, tag, jar, notes = metadata(root, args.tag)
    if args.command == "prepare":
        if args.check_git:
            check_git(root, tag)
        directory = root / "build/release"
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "notes.md").write_text(notes + "\n", encoding="utf-8")
        if os.environ.get("GITHUB_OUTPUT"):
            with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
                output.write(f"version={version}\ntag={tag}\njar={jar}\n")
    else:
        verify_jar(root, jar, version)
    print(f"{args.command}: {tag} - {jar}")


if __name__ == "__main__":
    main()
