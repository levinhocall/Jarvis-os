"""Verify the disposable runner's debug package before offering it for download."""
import hashlib
import os
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath
from zipfile import ZipFile


def verify(apk: Path) -> None:
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    cert = subprocess.check_output([
        "keytool", "-exportcert", "-alias", "androiddebugkey", "-storepass", "android",
        "-keystore", str(Path(os.environ["ANDROID_USER_HOME"]) / "debug.keystore"),
    ])
    signing = subprocess.check_output([tools / "apksigner", "verify", "--print-certs", apk], text=True)
    signers = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]+)$", signing, re.M)
    if signers != [hashlib.sha256(cert).hexdigest()]:
        raise ValueError("Package must be signed by the runner's debug certificate")

    badging = subprocess.check_output([tools / "aapt", "dump", "badging", apk], text=True)
    if not re.search(r"^package: name='com\.jarvis\.assistant' ", badging, re.M):
        raise ValueError("Unexpected Android package")
    if "targetSdkVersion:'36'" not in badging or "application-debuggable" not in badging:
        raise ValueError("Expected the API 36 debug variant")

    private_names = {"local.properties", "google-services.json", "credentials.json", ".env"}
    token = re.compile(rb"AIza[\w-]{35}|gh[pousr]_[A-Za-z0-9]{36}|sk-(?:proj-)?[A-Za-z0-9_-]{32,}|-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----")
    with ZipFile(apk) as package:
        for member in package.infolist():
            name = PurePosixPath(member.filename).name.lower()
            if name in private_names or name.startswith(".env.") or name.endswith((".jks", ".keystore", ".p12", ".pfx", ".db", ".sqlite", ".sqlite3")):
                raise ValueError("Package contains a private-file candidate")
            with package.open(member) as stream:
                tail = b""
                while block := stream.read(1024 * 1024):
                    data = tail + block
                    if token.search(data):
                        raise ValueError("Package contains a credential candidate")
                    tail = data[-128:]
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    apk.with_suffix(".apk.sha256").write_text(f"{digest}  {apk.name}\n")
    print(f"Verified debug package SHA-256 {digest}")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
