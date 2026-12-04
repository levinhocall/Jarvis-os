"""Verify the disposable runner's debug package before offering it for download."""
import hashlib
import os
import re
import subprocess
import sys
from pathlib import Path, PurePosixPath
from zipfile import ZipFile

from apk_integrity import identity, verify_apk


def verify(apk: Path) -> None:
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
    cert = subprocess.check_output([
        "keytool", "-exportcert", "-alias", "androiddebugkey", "-storepass", "android",
        "-keystore", str(Path(os.environ["ANDROID_USER_HOME"]) / "debug.keystore"),
    ])
    before = identity(apk)
    digest = verify_apk(apk, tools, hashlib.sha256(cert).hexdigest(), require_debug=True)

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
    if before != identity(apk):
        raise ValueError("APK changed during private-file inspection")
    apk.with_suffix(".apk.sha256").write_text(f"{digest}  {apk.name}\n")
    print(f"Verified debug package SHA-256 {digest}")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
