#!/usr/bin/env python3
"""Build the K90 firmware fetcher APK.

Requires JDK 17 and Android SDK (platforms/android-36, build-tools/36.0.0).
Environment:
  JAVA_HOME        JDK home
  ANDROID_HOME     Android SDK root
  FETCHER_KEYSTORE optional signing keystore (default: build/debug.keystore, auto-generated)
  FETCHER_KEYSTORE_PASS optional store/key password (default: android)
  FETCHER_KEY_ALIAS optional key alias (default: fetcher)
  FETCHER_OUT      optional output APK path
"""
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sdk = Path(os.environ['ANDROID_HOME'])
jdk = Path(os.environ['JAVA_HOME']) / 'bin'
tools = sdk / 'build-tools' / '36.0.0'
android_jar = sdk / 'platforms' / 'android-36' / 'android.jar'
build = ROOT / 'build'
if build.exists():
    shutil.rmtree(build)
build.mkdir(parents=True)


def run(*args):
    args = [str(a) for a in args]
    print('+', ' '.join(args), flush=True)
    subprocess.run(args, check=True, cwd=ROOT)


# Manifest + assets (no Android resources besides framework references).
run(tools / 'aapt2.exe', 'link', '-I', android_jar,
    '--manifest', ROOT / 'AndroidManifest.xml',
    '-A', ROOT / 'assets', '-o', build / 'base.apk')

# Compile Java.
sources = [str(p) for p in sorted((ROOT / 'src').rglob('*.java'))]
classes = build / 'classes'
classes.mkdir()
run(jdk / 'javac.exe', '--release', '8', '-encoding', 'UTF-8',
    '-cp', android_jar, '-d', classes, *sources)

# Dex + inject into the APK.
run(jdk / 'jar.exe', 'cf', build / 'classes.jar', '-C', classes, '.')
dex = build / 'dex'
dex.mkdir()
run(tools / 'd8.bat', '--lib', android_jar, '--min-api', '33', '--output', dex, build / 'classes.jar')
unsigned = build / 'unsigned.apk'
shutil.copyfile(build / 'base.apk', unsigned)
with zipfile.ZipFile(unsigned, 'a', zipfile.ZIP_DEFLATED) as apk:
    apk.write(dex / 'classes.dex', 'classes.dex')

# Align + sign.
run(tools / 'zipalign.exe', '-p', '-f', '4', unsigned, build / 'aligned.apk')
password = os.environ.get('FETCHER_KEYSTORE_PASS', 'android')
alias = os.environ.get('FETCHER_KEY_ALIAS', 'fetcher')
keystore = Path(os.environ.get('FETCHER_KEYSTORE', build / 'debug.keystore'))
if not keystore.exists():
    keystore.parent.mkdir(parents=True, exist_ok=True)
    run(jdk / 'keytool.exe', '-genkeypair', '-keystore', keystore,
        '-storepass', password, '-keypass', password, '-alias', alias,
        '-dname', 'CN=annibale firmware fetcher', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000')
out = Path(os.environ.get('FETCHER_OUT', build / 'K90-Firmware-Fetcher.apk'))
out.parent.mkdir(parents=True, exist_ok=True)
run(tools / 'apksigner.bat', 'sign', '--ks', keystore, '--ks-pass', 'pass:' + password,
    '--key-pass', 'pass:' + password, '--ks-key-alias', alias, '--v2-signing-enabled', 'true',
    '--v3-signing-enabled', 'true', '--out', out, build / 'aligned.apk')
run(tools / 'apksigner.bat', 'verify', '--verbose', '--print-certs', out)
print('built', out)
