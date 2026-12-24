# SPDX-License-Identifier: GPL-3.0-only
"""Build with Google's Android SDK and a JDK. Uses the bundled LSPosed library, without a Gradle download."""
import argparse
import getpass
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parent
SRC = ROOT / 'app/src/main'
PACKAGE = 'cn.arycat.pods'

def run(*args):
    subprocess.run(list(map(str, args)), check=True)

def build():
    parser = argparse.ArgumentParser()
    parser.add_argument('--platform', type=Path, help='directory containing API 37 android.jar')
    parser.add_argument('--tools', type=Path, help='directory containing aapt2, zipalign, lib/d8.jar, lib/apksigner.jar')
    parser.add_argument('--out', type=Path, default=ROOT/'build/PodsLink-0.8.0.apk')
    args = parser.parse_args()
    sdk = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', '.')))
    platform = args.platform or sdk / 'platforms/android-37.0'
    if not args.platform and not platform.is_dir():
        platform = sdk / 'platforms/android-37'
    jar = platform / 'android.jar'
    tools = args.tools or sdk / 'build-tools/37.0.0'
    compat = ROOT/'app/libs/hiddenapibypass-6.2.jar'
    if hashlib.sha256(compat.read_bytes()).hexdigest() != '72ac984da7629f68e396c6fe54956cf71a05aa0834467cd592deeca72b2d6d8f':
        raise SystemExit('Unexpected AndroidHiddenApiBypass 6.2 hash. Check THIRD_PARTY.md.')
    output = args.out.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    key = Path(os.environ.get('PODSLINK_KEYSTORE', str(Path.home()/'.android/podslink-dual-test.p12')))
    key.parent.mkdir(parents=True, exist_ok=True)
    if not os.environ.get('PODSLINK_STORE_PASSWORD'):
        password = getpass.getpass('Local signing password (6+ characters): ')
        if len(password) < 6:
            raise SystemExit('A signing password of at least six characters is required.')
        if not key.exists() and password != getpass.getpass('Confirm signing password: '):
            raise SystemExit('Passwords do not match.')
        os.environ['PODSLINK_STORE_PASSWORD'] = password
    if not key.exists():
        run('keytool','-genkeypair','-alias','podslink','-keyalg','RSA','-keysize','3072',
            '-validity','3650','-dname','CN=PodsLink Test Build','-storetype','PKCS12',
            '-keystore',key,'-storepass:env','PODSLINK_STORE_PASSWORD',
            '-keypass:env','PODSLINK_STORE_PASSWORD')
    with tempfile.TemporaryDirectory() as tmp:
        t = Path(tmp)
        gen, classes, dex = [t/name for name in ('gen','classes','dex')]
        for d in (gen, classes, dex): d.mkdir()
        # Gradle injects the application ID; aapt2 alone needs it in the manifest.
        ET.register_namespace('android','http://schemas.android.com/apk/res/android')
        manifest = ET.parse(SRC/'AndroidManifest.xml')
        manifest.getroot().set('package', PACKAGE)
        manifest.write(t/'manifest.xml', encoding='utf-8', xml_declaration=True)
        run(tools/'aapt2','compile','--dir',SRC/'res','-o',t/'res.zip')
        run(tools/'aapt2','link','-I',jar,'--manifest',t/'manifest.xml','--java',gen,'-A',SRC/'assets',
            '--min-sdk-version','37','--target-sdk-version','37','--version-code','19','--version-name','0.8.0',
            '--rename-manifest-package','cn.arycat.pods.android17.dual','-o',t/'base.apk',t/'res.zip')
        sources = sorted((SRC/'java').rglob('*.java')) + sorted(gen.rglob('*.java'))
        run('java','-m','jdk.compiler/com.sun.tools.javac.Main','-source','17','-target','17','-encoding','UTF-8',
            '-classpath',os.pathsep.join(map(str,[jar,compat])),'-d',classes,*sources)
        with zipfile.ZipFile(t/'program.jar','w') as z:
            for f in sorted(classes.rglob('*.class')):
                z.writestr(zipfile.ZipInfo(f.relative_to(classes).as_posix()), f.read_bytes())
        run('java','-cp',tools/'lib/d8.jar','com.android.tools.r8.D8','--release','--min-api','36',
            '--lib',jar,'--output',dex,t/'program.jar',compat)
        with zipfile.ZipFile(t/'base.apk','a') as z:
            # Archive timestamps also affect the APK signature. Use the fixed ZIP epoch.
            for f in sorted(dex.glob('*.dex')):
                z.writestr(zipfile.ZipInfo(f.name), f.read_bytes(), compress_type=zipfile.ZIP_DEFLATED)
        run(tools/'zipalign','-f','4',t/'base.apk',t/'aligned.apk')
        signer = ['java','-jar',tools/'lib/apksigner.jar']
        run(*signer,'sign','--ks',key,'--ks-pass','env:PODSLINK_STORE_PASSWORD','--ks-key-alias','podslink',
            '--v4-signing-enabled','false','--out',t/'signed.apk',t/'aligned.apk')
        run(*signer,'verify','--verbose',t/'signed.apk')
        run(tools/'zipalign','-c','4',t/'signed.apk')
        shutil.copy2(t/'signed.apk',output)
    print(output)

if __name__ == '__main__':
    build()
