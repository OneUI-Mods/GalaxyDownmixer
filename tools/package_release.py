"""リポジトリのリリース鍵で署名し、配布物を検証する。"""

import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import zipfile


ROOT = Path(__file__).resolve().parents[1]


def run(*args):
    subprocess.run([str(arg) for arg in args], cwd=ROOT, check=True)


def output(*args):
    return subprocess.check_output([str(arg) for arg in args], cwd=ROOT, text=True).strip()


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify_no_jar_signatures(entries):
    signature = re.compile(r"META-INF/(?:MANIFEST[.]MF|[^/]+[.](?:SF|RSA|DSA|EC)|SIG-[^/]+)", re.IGNORECASE)
    found = [name for name in entries if signature.fullmatch(name)]
    if found:
        raise SystemExit(f"Unexpected JAR signature files: {found}")


def main():
    if output("git", "status", "--porcelain"):
        raise SystemExit("Commit the release sources before packaging.")
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        raise SystemExit("Set ANDROID_HOME to the Android SDK.")
    tools = Path(sdk) / "build-tools" / "37.0.0"
    on_windows = os.name == "nt"
    apksigner = tools / ("apksigner.bat" if on_windows else "apksigner")
    aapt2 = tools / ("aapt2.exe" if on_windows else "aapt2")
    zipalign = tools / ("zipalign.exe" if on_windows else "zipalign")
    signing = ROOT / ".signing"
    key = signing / "release.p12"
    password = signing / "password"
    if not key.is_file() or not password.is_file():
        raise SystemExit("The existing release key and its private password file are required.")
    revision = output("git", "rev-parse", "HEAD")
    run(ROOT / ("gradlew.bat" if on_windows else "gradlew"), ":app:testDebugUnitTest",
        ":app:lintRelease", ":app:assembleRelease", "--console=plain")
    unsigned = ROOT / "app/build/outputs/apk/release/app-release-unsigned.apk"
    manifest = output(aapt2, "dump", "badging", unsigned)
    match = re.search(r"^package: name='net\.ryuya_dev\.galaxydownmixervector' versionCode='(\d+)' versionName='([0-9.]+)'", manifest)
    if not match or "application-debuggable" in manifest or not re.search(
            r"^(?:minSdkVersion|sdkVersion):'31'$", manifest, re.MULTILINE):
        raise SystemExit("Unexpected release manifest.")
    version_code, version = match.groups()
    folder = ROOT / "dist"
    folder.mkdir(exist_ok=True)
    prefix = f"GalaxyDownmixer-{version}"
    apk, aligned = folder / f"{prefix}.apk", folder / "aligned.apk"
    run(zipalign, "-P", "16", "-f", "4", unsigned, aligned)
    try:
        run(apksigner, "sign", "--v1-signing-enabled", "false", "--ks", key, "--ks-key-alias", "galaxy-downmixer-release",
            "--ks-pass", f"file:{password}", "--out", apk, aligned)
    finally:
        aligned.unlink(missing_ok=True)
    run(zipalign, "-c", "-P", "16", "4", apk)
    signature = output(apksigner, "verify", "--verbose", "--print-certs", apk)
    if "Android Debug" in signature:
        raise SystemExit("A release package must use the release certificate.")
    digest = re.search(r"certificate SHA-256 digest: ([0-9a-f]{64})", signature).group(1)
    fingerprint = signing / "certificate-sha256.txt"
    if fingerprint.exists() and fingerprint.read_text().strip() != digest:
        raise SystemExit("Release signing certificate changed.")
    fingerprint.write_text(digest + "\n", encoding="utf-8")
    (folder / f"{apk.name}.idsig").unlink(missing_ok=True)

    with zipfile.ZipFile(apk) as archive:
        verify_no_jar_signatures(archive.namelist())
        required = {"assets/THIRD_PARTY_NOTICES.txt", "assets/licenses/Apache-2.0.txt",
                    "assets/licenses/DexKit-Core-LGPL-3.0.txt", "assets/licenses/GPL-3.0.txt",
                    "assets/licenses/xposed-runtime-kit-MIT.txt",
                    "META-INF/xposed/scope.list", "META-INF/xposed/java_init.list",
                    "lib/arm64-v8a/libdexkit.so"}
        if not required.issubset(archive.namelist()):
            raise SystemExit(f"Release entries missing: {required.difference(archive.namelist())}")
        assert archive.read("META-INF/xposed/scope.list").strip() == b"com.apple.android.music"
        assert b"autoHotReload=true" in archive.read("META-INF/xposed/module.prop")
    sig_file = folder / f"{prefix}-signature.txt"
    sig_file.write_text(signature + "\n", encoding="utf-8")
    source = folder / f"{prefix}-source.zip"
    run("git", "archive", "--format=zip", f"--prefix={prefix}/", "-o", source, revision)
    metadata = folder / "release-metadata.json"
    metadata.write_text(json.dumps({"packageName": "net.ryuya_dev.galaxydownmixervector", "versionCode": int(version_code),
        "versionName": version, "commit": revision, "apk": apk.name, "sha256": sha256(apk),
        "certificateSha256": digest}, indent=2) + "\n", encoding="utf-8")
    (folder / "SHA256SUMS.txt").write_text("".join(f"{sha256(item)}  {item.name}\n" for item in
        (apk, source, sig_file, metadata)), encoding="utf-8")
    print(f"Verified {apk.name} and matching source at {revision}")


if __name__ == "__main__":
    main()
