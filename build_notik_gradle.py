"""Build the real MDC 1.14 Material3Expressive app and sign with the restored key."""
from __future__ import annotations

import hashlib
import os
import re
import shutil
import subprocess
import urllib.request
import zipfile
from pathlib import Path

from keystore_utils import preflight_keystore

GRADLE_VERSION = "8.13"
GRADLE_SHA256 = "20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78"
ENTRY = "com.nguoiquanli.notiksb.Hooks"


def run(args, *, cwd=None, env=None):
    result = subprocess.run([str(x) for x in args], cwd=cwd, env=env, text=True,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if result.returncode:
        raise RuntimeError(f"{Path(str(args[0])).name} thất bại ({result.returncode}):\n"
                           + "\n".join(result.stdout.splitlines()[-250:]))
    return result.stdout


def gradle_executable(work):
    archive = work / f"gradle-{GRADLE_VERSION}-bin.zip"
    if archive.is_file() and hashlib.sha256(archive.read_bytes()).hexdigest() != GRADLE_SHA256:
        archive.unlink()
    if not archive.is_file():
        urllib.request.urlretrieve(
            f"https://services.gradle.org/distributions/gradle-{GRADLE_VERSION}-bin.zip", archive)
    if hashlib.sha256(archive.read_bytes()).hexdigest() != GRADLE_SHA256:
        archive.unlink(missing_ok=True)
        raise RuntimeError("Bản tải Gradle không khớp SHA-256 chính thức")
    binary = work / f"gradle-{GRADLE_VERSION}/bin/gradle"
    if not binary.is_file():
        with zipfile.ZipFile(archive) as z:
            z.extractall(work)
    binary.chmod(binary.stat().st_mode | 0o111)
    return binary


def build_module(project, destination, toolchain_info, keystore, alias, store_pass,
                 key_pass, store_type, version_code, version_name):
    project, destination, keystore = (Path(x).resolve() for x in (project, destination, keystore))
    if not isinstance(version_code, int) or not 1 <= version_code <= 2147483647:
        raise ValueError("VERSION_CODE phải từ 1 đến 2147483647")
    if not isinstance(version_name, str) or not re.fullmatch(r"[A-Za-z0-9._-]+", version_name):
        raise ValueError("VERSION_NAME chỉ gồm chữ, số, dấu chấm, gạch dưới hoặc gạch ngang")
    work = project.parent
    tools = Path(toolchain_info["tools"])
    sdk = tools.parent.parent
    java = Path(toolchain_info["java"])
    for required in (tools / "zipalign", tools / "lib/apksigner.jar", sdk / "platforms/android-35/android.jar"):
        if not required.is_file():
            raise FileNotFoundError("Thiếu thành phần SDK: " + str(required))
    expected = (project / "app/src/main/resources/META-INF/xposed/java_init.list").read_text().strip()
    if expected != ENTRY:
        raise RuntimeError("LSPosed entry sai: " + expected)
    gradle_file = project / "app/build.gradle"
    source = gradle_file.read_text()
    source, c1 = re.subn(r"(?m)^\s*versionCode\s+\d+", f"        versionCode {version_code}", source)
    source, c2 = re.subn(r"(?m)^\s*versionName\s+'[^']*'", f"        versionName '{version_name}'", source)
    if (c1, c2) != (1, 1) or "material:1.14.0" not in source:
        raise RuntimeError("Cấu hình Gradle không khớp mã nguồn M3 Expressive")
    gradle_file.write_text(source)
    (project / "local.properties").write_text("sdk.dir=" + str(sdk) + "\n")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java.resolve().parent.parent)
    env["ANDROID_HOME"] = str(sdk)
    env["ANDROID_SDK_ROOT"] = str(sdk)
    env["NOTIK_STORE_PASS"] = store_pass
    env["NOTIK_KEY_PASS"] = key_pass or store_pass
    gradle = gradle_executable(work)
    print("Đang biên dịch Material Components 1.14.0 bằng Gradle 8.13...")
    output = run([gradle, ":app:assembleRelease", "--no-daemon", "--console=plain"], cwd=project, env=env)
    print("\n".join(output.splitlines()[-18:]))
    unsigned = project / "app/build/outputs/apk/release/app-release-unsigned.apk"
    if not unsigned.is_file():
        raise FileNotFoundError("Gradle không xuất APK release chưa ký: " + str(unsigned))
    checked = preflight_keystore(keystore, alias, store_pass, key_pass or store_pass,
                                java=str(java), work=work / "notik-signing",
                                requested_type=store_type)
    aligned = work / "notik-aligned.apk"
    run([tools / "zipalign", "-f", "-p", "4", unsigned, aligned], env=env)
    destination.parent.mkdir(parents=True, exist_ok=True)
    run([java, "-jar", tools / "lib/apksigner.jar", "sign", "--ks", checked["path"],
         "--ks-key-alias", alias, "--ks-pass", "env:NOTIK_STORE_PASS",
         "--key-pass", "env:NOTIK_KEY_PASS", "--ks-type", checked["type"],
         "--out", destination, aligned], env=env)
    verify = run([java, "-jar", tools / "lib/apksigner.jar", "verify", "--verbose",
                  "--print-certs", destination], env=env)
    digest = re.search(r"(?m)^Signer #1 certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", verify)
    if not digest or digest.group(1).lower() != checked["certificate_sha256"]:
        raise RuntimeError("APK không khớp chữ ký JKS được khôi phục")
    run([tools / "zipalign", "-c", "-p", "4", destination], env=env)
    with zipfile.ZipFile(destination) as apk:
        if apk.testzip() is not None:
            raise RuntimeError("APK bị lỗi ZIP")
        if apk.read("META-INF/xposed/java_init.list").decode().strip() != ENTRY:
            raise RuntimeError("APK không chứa LSPosed entry")
    return {"apk": str(destination), "bytes": destination.stat().st_size,
            "sha256": hashlib.sha256(destination.read_bytes()).hexdigest(),
            "signed_verified": True, "material3_expressive": True}
