import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import apk_integrity as apk


class ApkIntegrityTest(unittest.TestCase):
    SIGNER = "a" * 64
    BADGING = "package: name='com.jarvis.assistant' versionCode='1'\ntargetSdkVersion:'36'\n"

    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.directory = Path(temporary.name)
        self.file = self.directory / "candidate.apk"
        self.file.write_bytes(b"fixture, not an APK")
        self.digest = hashlib.sha256(self.file.read_bytes()).hexdigest()

    def signers(self, *digests):
        return "\n".join(f"Signer #{i} certificate SHA-256 digest: {digest}"
                         for i, digest in enumerate(digests, 1))

    def test_matching_trusted_hash_single_signer_and_package(self):
        with patch.object(apk, "android_tool", side_effect=[self.signers(self.SIGNER), self.BADGING]) as tool:
            self.assertEqual(self.digest, apk.verify_apk(self.file, self.directory, self.SIGNER.upper(),
                                                         expected_sha256=self.digest.upper()))
            self.assertEqual(["apksigner", "aapt"], [call.args[0].name for call in tool.call_args_list])

    def test_hash_mismatch_stops_before_inspecting_the_file_with_tools(self):
        with patch.object(apk, "android_tool") as tool:
            with self.assertRaisesRegex(ValueError, "SHA-256 did not match"):
                apk.verify_apk(self.file, self.directory, self.SIGNER, expected_sha256="0" * 64)
            tool.assert_not_called()

    def test_bad_signer_or_extra_signer_never_reaches_package_parser(self):
        for signed in [self.signers("b" * 64), self.signers(self.SIGNER, "b" * 64)]:
            with self.subTest(signers=signed), patch.object(apk, "android_tool", return_value=signed) as tool:
                with self.assertRaisesRegex(ValueError, "exactly one current signer"):
                    apk.verify_apk(self.file, self.directory, self.SIGNER)
                tool.assert_called_once()

    def test_package_variant_and_expected_debug_target(self):
        debug = self.BADGING + "application-debuggable\n"
        for badging, target_debug, error in [
            (self.BADGING.replace("com.jarvis.assistant", "com.other.app"), False, "expected JARVIS package"),
            (debug, False, "debuggable state"),
            (debug.replace("'36'", "'35'"), True, "API 36"),
        ]:
            with self.subTest(badging=badging), patch.object(
                apk, "android_tool", side_effect=[self.signers(self.SIGNER), badging],
            ), self.assertRaisesRegex(ValueError, error):
                apk.verify_apk(self.file, self.directory, self.SIGNER, require_debug=target_debug)
        with patch.object(apk, "android_tool", side_effect=[self.signers(self.SIGNER), debug]):
            self.assertEqual(self.digest, apk.verify_apk(self.file, self.directory, self.SIGNER, require_debug=True))

    def test_rejects_a_file_changed_after_the_initial_digest(self):
        def change_file(tool, *_args):
            if tool.name == "apksigner":
                self.file.write_bytes(b"replacement")
                return self.signers(self.SIGNER)
            return self.BADGING

        with patch.object(apk, "android_tool", side_effect=change_file), self.assertRaisesRegex(ValueError, "changed"):
            apk.verify_apk(self.file, self.directory, self.SIGNER, expected_sha256=self.digest)
