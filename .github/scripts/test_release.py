from pathlib import Path
import subprocess
import tempfile
import unittest
import zipfile

import release


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.properties = self.root / "gradle.properties"
        self.properties.write_text("mod_version=1.0.5\nminecraft_version=1.20.1\nmod_id=ae2lattice\n", encoding="utf-8")
        self.changelog = self.root / "CHANGELOG.md"
        self.changelog.write_text("## 1.0.5\n\n- New release.\n\n## 1.0.4\n\n- Older.\n", encoding="utf-8")

    def test_version_notes_and_tag_agree_without_overrides(self):
        version, tag, jar, notes = release.metadata(self.root, "v1.0.5")
        self.assertEqual(("1.0.5", "v1.0.5", "build/libs/ae2lattice-1.20.1-1.0.5.jar", "- New release."),
                         (version, tag, jar, notes))
        with self.assertRaises(ValueError):
            release.metadata(self.root, "v1.0.6")

    def test_missing_notes_and_unstable_versions_are_rejected(self):
        for content in ["## 1.0.4\nOld", "## 1.0.5\n\n## 1.0.4\nOld"]:
            self.changelog.write_text(content, encoding="utf-8")
            with self.assertRaises(ValueError):
                release.metadata(self.root)
        for version in ["1.0.5-dev", "1.0", "01.0.5", "v1.0.5"]:
            self.properties.write_text(f"mod_version={version}\nminecraft_version=1.20.1\nmod_id=ae2lattice\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                release.metadata(self.root)

    def test_jar_verification_detects_wrong_protocol_version_and_changed_artifact(self):
        file = self.root / "lattice.jar"
        fields = {"Specification-Title": "ae2lattice", "Implementation-Version": "1.0.5",
                  "Lattice-Update-Repository": release.REPOSITORY, "Lattice-Minecraft": "1.20.1",
                  "Lattice-Loader": "forge", "Lattice-Base-Protocol": "9", "Lattice-Update-Format": "1"}

        def write(overrides=None, mod_version="1.0.5"):
            with zipfile.ZipFile(file, "w") as jar:
                jar.writestr("META-INF/MANIFEST.MF", "\r\n".join(f"{k}: {v}" for k, v in {**fields, **(overrides or {})}.items()))
                jar.writestr("META-INF/mods.toml", f'version="{mod_version}"\n')
                jar.writestr("dev/ae2lattice/Lattice.class", b"fixture")

        for field, value in [("Lattice-Base-Protocol", "10"), ("Implementation-Version", "1.0.4"),
                             ("Lattice-Loader", "fabric"), ("Lattice-Update-Repository", "other/repo")]:
            write({field: value})
            with self.assertRaises(ValueError):
                release.verify_jar(self.root, file.name, "1.0.5")
        write(mod_version="1.0.4")
        with self.assertRaises(ValueError):
            release.verify_jar(self.root, file.name, "1.0.5")
        write()
        release.verify_jar(self.root, file.name, "1.0.5")
        release.verify_jar(self.root, file.name, "1.0.5")
        with zipfile.ZipFile(file, "a") as jar:
            jar.writestr("changed", "different bytes")
        with self.assertRaises(ValueError):
            release.verify_jar(self.root, file.name, "1.0.5")

    def test_existing_tag_cannot_release_different_commit(self):
        def git(*args):
            return subprocess.check_output(["git", *args], cwd=self.root, stderr=subprocess.DEVNULL)
        git("init")
        git("add", ".")
        git("-c", "user.name=Release Test", "-c", "user.email=test@example.invalid", "commit", "-m", "first")
        git("tag", "v1.0.5")
        release.check_git(self.root, "v1.0.5")
        release.check_git(self.root, "v1.0.6")
        git("-c", "user.name=Release Test", "-c", "user.email=test@example.invalid", "commit", "--allow-empty", "-m", "next")
        with self.assertRaises(ValueError):
            release.check_git(self.root, "v1.0.5")


if __name__ == "__main__":
    unittest.main()
