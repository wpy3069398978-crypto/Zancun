"""Provision an isolated Android 8 emulator using the official SDK archive.

Uses the existing SDK license acceptance; never overwrites an existing AVD.
"""
from pathlib import Path
import hashlib
import os
import urllib.request
import zipfile

sdk = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk'
if not (sdk / 'licenses/android-sdk-license').exists():
    raise SystemExit('Android SDK license acceptance is missing')
target = sdk / 'system-images/android-26/google_apis/x86_64'
if not (target / 'system.img').exists():
    archive = Path('build/tooling/api26.zip')
    archive.parent.mkdir(parents=True, exist_ok=True)
    expected = '0eb13cc91cf164b617eaf85e4030289cb18189de'
    if not archive.exists():
        print('Downloading official API 26 system image (981MB)', flush=True)
        with urllib.request.urlopen('https://dl.google.com/android/repository/sys-img/google_apis/x86_64-26_r16.zip', timeout=60) as source, archive.open('wb') as dest:
            count = 0
            while chunk := source.read(1024 * 1024):
                dest.write(chunk)
                count += len(chunk)
                if count % (100 * 1024 * 1024) == 0:
                    print(f'{count // (1024*1024)}MB downloaded', flush=True)
    digest = hashlib.sha1()
    with archive.open('rb') as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    if digest.hexdigest() != expected:
        raise SystemExit('Archive checksum mismatch; no extraction performed')
    target.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(archive) as z:
        for name in z.namelist():
            if not name.startswith('x86_64/') or '..' in Path(name).parts:
                raise SystemExit('Unexpected archive layout')
        z.extractall(target.parent)
    print('SDK image checksum verified and installed', flush=True)
avd_home = Path.home() / '.android/avd'
avd = avd_home / 'Stash_API26.avd'
if not avd.exists():
    avd.mkdir(parents=True)
    (avd / 'config.ini').write_text('''AvdId=Stash_API26
avd.ini.encoding=UTF-8
avd.ini.displayname=Stash API 26
abi.type=x86_64
disk.dataPartition.size=2G
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=1536
hw.lcd.width=720
hw.lcd.height=1280
hw.lcd.density=320
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader
image.sysdir.1=system-images\\android-26\\google_apis\\x86_64\\
tag.id=google_apis
tag.display=Google APIs
PlayStore.enabled=false
showDeviceFrame=no
''', encoding='utf-8')
    (avd_home / 'Stash_API26.ini').write_text(f'avd.ini.encoding=UTF-8\npath={avd}\npath.rel=avd\\Stash_API26.avd\ntarget=android-26\n', encoding='utf-8')
print('Stash_API26 ready', flush=True)
