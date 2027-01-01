#!/usr/bin/env python3
"""Build Dimly APK without Gradle (no daemon / no TCP), reusing the
toolchain already downloaded for Netting.

Pipeline: aapt2 compile+link -> javac (app + R) -> d8 -> zipalign -> apksigner.
Pure Java, no third-party dependencies.
"""
import os
import pathlib
import shutil
import subprocess
import sys
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent          # manual/
PROJECT = ROOT.parent                                    # dimly/
TOOLCHAIN = PROJECT.parent / "netting" / ".toolchain"
SDK = TOOLCHAIN / "android-sdk"
BUILD_TOOLS = SDK / "build-tools" / "35.0.0"
ANDROID_JAR = SDK / "platforms" / "android-35" / "android.jar"
JAVA_HOME = TOOLCHAIN / "jdk"
BUILD = ROOT / "build"
KEYSTORE = PROJECT.parent / "netting" / "manual" / "debug.keystore"

VERSION_CODE = "2"
VERSION_NAME = "0.2.0"
PACKAGE = "dev.dimly.muse"

ENV = dict(os.environ)
ENV["JAVA_HOME"] = str(JAVA_HOME)
ENV["PATH"] = f"{JAVA_HOME}/bin:" + ENV.get("PATH", "")


def run(cmd):
    print("+", " ".join(str(c) for c in cmd)[:300], flush=True)
    r = subprocess.run([str(c) for c in cmd], env=ENV, text=True,
                       capture_output=True)
    if r.stdout:
        print(r.stdout[-4000:])
    if r.returncode != 0:
        print(r.stderr[-8000:], file=sys.stderr)
        raise SystemExit(f"FAILED ({r.returncode}): {cmd[0]}")
    return r


def main():
    if BUILD.exists():
        shutil.rmtree(BUILD)
    (BUILD / "flat").mkdir(parents=True)
    (BUILD / "gen").mkdir(parents=True)

    aapt2 = BUILD_TOOLS / "aapt2"
    flat = BUILD / "flat" / "app.zip"
    run([aapt2, "compile", "--dir", PROJECT / "app/src/main/res", "-o", flat])

    manifest_src = (PROJECT / "app/src/main/AndroidManifest.xml").read_text()
    manifest_out = BUILD / "AndroidManifest.xml"
    manifest_out.write_text(manifest_src.replace(
        "<manifest ", f'<manifest package="{PACKAGE}" ', 1))

    resources_apk = BUILD / "resources.apk"
    run([
        aapt2, "link",
        "-o", resources_apk,
        "-I", ANDROID_JAR,
        "--manifest", manifest_out,
        "--version-code", VERSION_CODE,
        "--version-name", VERSION_NAME,
        "--min-sdk-version", "26",
        "--target-sdk-version", "35",
        "--java", BUILD / "gen",
        flat,
    ])

    # Shizuku AARs (reused from Netting's resolved deps): classes.jar only,
    # they carry no resources.
    deps_dir = PROJECT.parent / "netting" / "manual" / "deps"
    lib_jars = []
    for aar in sorted(deps_dir.glob("dev.rikka.shizuku__*.aar")):
        dest = BUILD / "extracted" / aar.stem
        dest.mkdir(parents=True)
        with zipfile.ZipFile(aar) as z:
            z.extractall(dest)
        lib_jars.append(dest / "classes.jar")
    annotation_jar = deps_dir / "androidx.annotation__annotation-jvm-1.8.1.jar"

    sources = [str(p) for p in (PROJECT / "app/src/main/java").rglob("*.java")]
    sources += [str(p) for p in (BUILD / "gen").rglob("R.java")]
    classes = BUILD / "classes"
    classes.mkdir()
    classpath = ":".join([str(ANDROID_JAR), str(annotation_jar)]
                         + [str(j) for j in lib_jars])
    run([JAVA_HOME / "bin/javac", "-cp", classpath, "-d", classes,
         "-source", "17", "-target", "17", *sources])

    app_jar = BUILD / "app.jar"
    run([JAVA_HOME / "bin/jar", "cf", app_jar, "-C", classes, "."])

    dex_dir = BUILD / "dex"
    dex_dir.mkdir()
    run([BUILD_TOOLS / "d8", "--min-api", "26", "--lib", ANDROID_JAR,
         "--output", dex_dir, app_jar, *lib_jars])
    dex_files = sorted(dex_dir.glob("classes*.dex"))
    print("dex files:", [(d.name, d.stat().st_size // 1024) for d in dex_files])

    unsigned = BUILD / "dimly-unsigned.apk"
    shutil.copy(resources_apk, unsigned)
    with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as z:
        for dex in dex_files:
            z.write(dex, dex.name)

    aligned = BUILD / "dimly-aligned.apk"
    run([BUILD_TOOLS / "zipalign", "-p", "-f", "4", unsigned, aligned])

    out_dir = PROJECT.parent / "your_files"
    out_dir.mkdir(exist_ok=True)
    out_apk = out_dir / f"Dimly-{VERSION_NAME}.apk"
    run([
        BUILD_TOOLS / "apksigner", "sign",
        "--ks", KEYSTORE,
        "--ks-pass", "pass:android",
        "--key-pass", "pass:android",
        "--ks-key-alias", "androiddebugkey",
        "--out", out_apk,
        aligned,
    ])
    run([BUILD_TOOLS / "apksigner", "verify", "--verbose", out_apk])
    print("APK:", out_apk, out_apk.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
