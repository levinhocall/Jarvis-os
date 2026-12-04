from contextlib import redirect_stdout, redirect_stderr
import hashlib
import io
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

    def test_upgrade_preflight_only_passes_strictly_increasing_version_and_same_signer(self):
        old = apk.VerifiedApk("0" * 64, self.SIGNER, apk.PACKAGE, 149)
        new = apk.VerifiedApk("1" * 64, self.SIGNER, apk.PACKAGE, 150)
        self.assertIsNone(apk.require_upgrade_compatibility(old, new))
        with self.assertRaisesRegex(ValueError, "higher than the baseline"):
            apk.require_upgrade_compatibility(old, old)
        with self.assertRaisesRegex(ValueError, "higher than the baseline"):
            apk.require_upgrade_compatibility(new, old)
        with self.assertRaisesRegex(ValueError, "signers differ"):
            apk.require_upgrade_compatibility(old, apk.VerifiedApk(new.digest, "b" * 64, new.package, 150))
        with self.assertRaisesRegex(ValueError, "package IDs differ"):
            apk.require_upgrade_compatibility(old, apk.VerifiedApk(new.digest, new.signer, "com.other.app", 150))

    def test_upgrade_cli_requires_both_trusted_artifacts_and_does_not_claim_installation(self):
        baseline = self.directory / "older.apk"
        baseline.write_bytes(b"older fixture")
        h = hashlib.sha256(baseline.read_bytes()).hexdigest()
        args = [str(self.file), "--build-tools", str(self.directory), "--sha256", self.digest,
                "--signer-sha256", self.SIGNER, "--baseline-apk", str(baseline)]
        with redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            apk.main(args)
        args += ["--baseline-sha256", h, "--baseline-signer-sha256", self.SIGNER, "--baseline-debug"]
        debug = self.BADGING.replace("targetSdkVersion:'36'", "targetSdkVersion:'35'") + "application-debuggable\n"
        newer = self.BADGING.replace("versionCode='1'", "versionCode='2'")
        stdout = io.StringIO()
        with patch.object(apk, "android_tool", side_effect=[
            self.signers(self.SIGNER), newer, self.signers(self.SIGNER), debug,
        ]), redirect_stdout(stdout):
            self.assertEqual(0, apk.main(args))
        self.assertIn("same signer and version 1 to 2", stdout.getvalue())
        self.assertIn("No installation or data-retention test", stdout.getvalue())
