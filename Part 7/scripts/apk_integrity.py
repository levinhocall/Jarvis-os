"""Verify an existing JARVIS APK without installing, building, signing or uploading it."""

import argparse
import hashlib
import os
from pathlib import Path
import re
import stat
import subprocess
import sys

PACKAGE = "com.jarvis.assistant"
MAX_APK_BYTES = 1024 * 1024 * 1024
APK_TIMEOUT = 120
SHA256 = re.compile(r"[0-9a-fA-F]{64}")
CERT_LINE = re.compile(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", re.M)
PACKAGE_LINE = re.compile(r"^package: name='([^']+)' ", re.M)


def identity(path: Path):
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode) or not 0 < info.st_size <= MAX_APK_BYTES:
        raise ValueError("Expected an APK regular file no larger than 1 GiB.")
    return info.st_dev, info.st_ino, info.st_size, info.st_mtime_ns, info.st_ctime_ns


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    total = 0
    with path.open("rb") as stream:
        while block := stream.read(1024 * 1024):
            total += len(block)
            if total > MAX_APK_BYTES:
                raise ValueError("APK exceeded the size limit during verification.")
            digest.update(block)
    return digest.hexdigest()


def android_tool(tool: Path, *args) -> str:
    # Use the explicitly selected official Build Tools; no PATH lookup or shell.
    result = subprocess.run([str(tool), *map(str, args)], capture_output=True, text=True, timeout=APK_TIMEOUT)
    if result.returncode != 0:
        raise ValueError(f"{tool.name} did not verify the APK.")
    return result.stdout


def verify_apk(apk: Path, tools: Path, signer_sha256: str, *,
               expected_sha256: str | None = None, require_debug: bool = False) -> str:
    if not SHA256.fullmatch(signer_sha256):
        raise ValueError("Expected a 64-character signer SHA-256 fingerprint.")
    if expected_sha256 is not None and not SHA256.fullmatch(expected_sha256):
        raise ValueError("Expected a 64-character APK SHA-256 digest.")
    apk = apk.absolute()
    tools = tools.resolve(strict=True)
    if not tools.is_dir():
        raise ValueError("Expected a trusted Android SDK Build Tools directory.")
    initial = identity(apk)
    digest = sha256_file(apk)
    if expected_sha256 is not None and digest != expected_sha256.lower():
        raise ValueError("APK SHA-256 did not match the trusted value.")

    if os.name == "nt":
        raise ValueError("Run this verifier with Linux or macOS Android SDK Build Tools.")
    signing = android_tool(tools / "apksigner", "verify", "--print-certs", apk)
    if [value.lower() for value in CERT_LINE.findall(signing)] != [signer_sha256.lower()]:
        raise ValueError("APK must have exactly one current signer with the expected fingerprint.")
    badging = android_tool(tools / "aapt", "dump", "badging", apk)
    if PACKAGE_LINE.findall(badging) != [PACKAGE]:
        raise ValueError("APK is not the expected JARVIS package.")
    is_debuggable = re.search(r"^application-debuggable\s*$", badging, re.M) is not None
    if is_debuggable != require_debug:
        raise ValueError("APK debuggable state did not match the requested build variant.")
    if require_debug and not re.search(r"^targetSdkVersion:'36'\s*$", badging, re.M):
        raise ValueError("Expected the API 36 debug variant.")
    if initial != identity(apk):
        raise ValueError("APK file changed during verification.")
    return digest


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", required=True, type=Path, help="Trusted SDK Build Tools directory")
    parser.add_argument("--sha256", required=True, help="Trusted 64-hex APK SHA-256 digest")
    parser.add_argument("--signer-sha256", required=True, help="Trusted 64-hex current signer certificate digest")
    parser.add_argument("--debug", action="store_true", help="Expect a debuggable APK, not the default release variant")
    args = parser.parse_args(argv)
    try:
        digest = verify_apk(args.apk, args.build_tools, args.signer_sha256,
                            expected_sha256=args.sha256, require_debug=args.debug)
    except ValueError as error:
        print(str(error), file=sys.stderr)
        return 1
    except (OSError, subprocess.SubprocessError):
        print("APK or SDK could not be read or verification timed out.", file=sys.stderr)
        return 1
    print(f"JARVIS package, signer, variant and SHA-256 verified: {digest}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
