"""Local tests for the owner acceptance helper; no network, Azure or credentials."""
import hashlib
import io
from pathlib import Path
import unittest
from unittest.mock import patch
import zipfile
from verify_api import safe_base, verify_hashes


class VerificationHelpersTest(unittest.TestCase):
    def test_trusted_endpoints_only(self):
        self.assertEqual(safe_base("http://127.0.0.1:8080/api"), "http://127.0.0.1:8080/api")
        self.assertEqual(safe_base("https://modernizer-123.centralindia.cloudapp.azure.com/api"),
                         "https://modernizer-123.centralindia.cloudapp.azure.com/api")
        for url in ("http://modernizer-123.centralindia.cloudapp.azure.com/api",
                    "https://other.example/api",
                    "https://modernizer-123.centralindia.cloudapp.azure.com@other.example/api",
                    "https://modernizer-123.centralindia.cloudapp.azure.com/api?secret=1"):
            with self.subTest(url=url), self.assertRaises(RuntimeError):
                safe_base(url)

    @staticmethod
    def fixture(extra=None):
        original = b"<java.version>1.8</java.version>"
        migrated = b"<java.version>21</java.version><artifactId>spring-boot-starter-parent</artifactId><version>3.4.13</version>"
        buffer = io.BytesIO()
        with zipfile.ZipFile(buffer, "w") as archive:
            archive.writestr("pom.xml", migrated)
            if extra:
                archive.writestr(extra, b"unsafe")
        before = hashlib.sha256(original).hexdigest()
        after = hashlib.sha256(migrated).hexdigest()
        manifest = f"header\nMODIFIED\tpom.xml\t{before}\t{after}\n".encode()
        return buffer.getvalue(), manifest, original

    def test_hashes_accept(self):
        archive, manifest, original = self.fixture()
        with patch("verify_api.subprocess.check_output", return_value=original):
            verify_hashes(archive, manifest, Path("."))

    def test_original_hash_mismatch(self):
        archive, manifest, _ = self.fixture()
        with patch("verify_api.subprocess.check_output", return_value=b"bad"), self.assertRaises(RuntimeError):
            verify_hashes(archive, manifest, Path("."))

    def test_unsafe_archive_path(self):
        archive, manifest, _ = self.fixture("../bad")
        with self.assertRaises(RuntimeError):
            verify_hashes(archive, manifest, Path("."))


if __name__ == "__main__":
    unittest.main()
