from pathlib import Path
import tempfile
import unittest

from prepare_desktop_release import EXTENSIONS, prepare


class DesktopReleaseFilenameTest(unittest.TestCase):
    def test_each_platform_stages_only_the_stable_filename(self):
        for platform, extension in EXTENSIONS.items():
            with self.subTest(platform=platform), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                package = root / f"original{extension}"
                package.write_bytes(b"installer contents")
                metadata = root / "metadata.properties"
                metadata.write_text("# generated\nversionName=3.2.1\nversionCode=99\n")
                destination = root / "public"
                output = prepare(str(package), platform, metadata, destination)
                self.assertEqual(list(destination.iterdir()), [destination / f"Harmonic-{platform}{extension}"])
                self.assertEqual(output.read_bytes(), package.read_bytes())

    def test_missing_or_ambiguous_packages_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for count in (0, 2):
                for i in range(count):
                    (root / f"package{i}.deb").touch()
                with self.assertRaises(ValueError):
                    prepare(str(root / "*.deb"), "linux", root / "unused", root / "public")

    def test_existing_release_file_is_never_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            package = root / "original.deb"
            package.write_bytes(b"new installer")
            metadata = root / "metadata.properties"
            metadata.write_text("versionName=3.2.1\n")
            destination = root / "public"
            destination.mkdir()
            existing = destination / "Harmonic-linux.deb"
            existing.write_bytes(b"existing installer")
            with self.assertRaises(FileExistsError):
                prepare(str(package), "linux", metadata, destination)
            self.assertEqual(existing.read_bytes(), b"existing installer")


if __name__ == "__main__":
    unittest.main()
