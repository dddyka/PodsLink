#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Check release metadata, upgrade compatibility, widget identities and offline notices."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import zipfile

def run(*args):
    return subprocess.check_output(list(map(str, args)), text=True)

def require(ok, detail):
    if not ok:
        raise SystemExit('FAIL  ' + detail)
    print('PASS  ' + detail)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('old', type=Path, help='0.7.0 APK')
    parser.add_argument('new', type=Path, help='0.7.1 APK')
    sdk = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', '.')))
    parser.add_argument('--tools', type=Path, default=sdk / 'build-tools/37.0.0')
    args = parser.parse_args()
    bt, pkg = args.tools, 'cn.arycat.pods.android17.dual'
    results = []
    for apk, version, code in [(args.old, '0.7.0', 13), (args.new, '0.7.1', 14)]:
        print(version, 'SHA-256', hashlib.sha256(apk.read_bytes()).hexdigest())
        with zipfile.ZipFile(apk) as z:
            names = z.namelist()
            require(z.testzip() is None and len(set(names)) == len(names), 'ZIP integrity, no duplicate entries')
            require({'classes.dex', 'AndroidManifest.xml', 'resources.arsc'} <= set(names), 'compiled resources and classes')
            for asset in ['GPL-3.0.txt', 'THIRD_PARTY_NOTICES.txt']:
                original = Path(__file__).resolve().parents[1] / 'app/src/main/assets' / asset
                require(z.read('assets/' + asset) == original.read_bytes(), 'original ' + asset)
        run(bt/'zipalign', '-c', '-P', '16', '4', apk)
        print('PASS  zipalign -c -P 16 4')
        signed = run('java', '-jar', bt/'lib/apksigner.jar', 'verify', '--verbose', '--print-certs', apk)
        cert = set(re.findall(r'certificate SHA-256 digest: ([a-fA-F0-9]{64})', signed))
        require('Verified using v3 scheme (APK Signature Scheme v3): true' in signed and len(cert) == 1, 'APK v3 verified')
        badging = run(bt/'aapt', 'dump', 'badging', apk)
        require(f"package: name='{pkg}' versionCode='{code}' versionName='{version}'" in badging, f'{pkg} code {code}')
        require("sdkVersion:'37'" in badging and "targetSdkVersion:'37'" in badging and "compileSdkVersion='37'" in badging, 'min/target/compile API 37')
        perm = run(bt/'aapt', 'dump', 'permissions', apk)
        require(all(('android.permission.' + name) not in perm for name in ['INTERNET', 'ACCESS_NETWORK_STATE', 'ACCESS_WIFI_STATE','BLUETOOTH_PRIVILEGED']), 'offline and no privileged Bluetooth permission')
        tree = run(bt/'aapt', 'dump', 'xmltree', apk, 'AndroidManifest.xml')
        providers = set(re.findall(r'android:name\([^)]*\)="(cn\.arycat\.pods\.BatteryWidget\$\w+)"', tree))
        require(len(providers) == 16 and tree.count('android.appwidget.action.APPWIDGET_UPDATE" (Raw:') == 16, '16 widget providers and update actions')
        if code >= 13:
            require(re.search(r'"cn\.arycat\.pods\.WidgetPin".*\n\s*A: android:exported\([^)]*\)=\(type 0x12\)0x0', tree), 'pin receipt receiver is private')
        results.append((cert, perm, providers))
    before, after = results
    require(before[0] == after[0], 'same signing certificate ' + next(iter(after[0])))
    perms = lambda text: set(re.findall(r"uses-permission[^:]*: name='([^']+)'", text))
    old_perms, new_perms = perms(before[1]), perms(after[1])
    require(old_perms and new_perms == old_perms | {'com.android.launcher.permission.INSTALL_SHORTCUT'}
            and len(new_perms) == len(old_perms) + 1, 'only new permission is launcher shortcut compatibility')
    require(before[2] == after[2], 'same provider class names')
    print(after[1].strip())

if __name__ == '__main__':
    main()
