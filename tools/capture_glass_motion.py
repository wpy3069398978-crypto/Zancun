"""Record actual liquid controls on a disposable emulator. Creates one owned fixture; never clears tables.

python tools/glass_smoke.py emulator-5554
Never accepts a physical-device serial. Uses only owned, artificial fixtures.
"""
import argparse
from contextlib import closing
import json
from pathlib import Path
import re
import shlex
import sqlite3
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET

parser = argparse.ArgumentParser()
parser.add_argument('serial')
parser.add_argument('--resume-ui', action='store_true')
args = parser.parse_args()
if not re.fullmatch(r'emulator-\d+', args.serial):
    raise SystemExit('Disposable emulator required')
adb = Path.home() / 'AppData/Local/Android/Sdk/platform-tools/adb.exe'
out = Path('docs/v1.2.0/screenshots')
out.mkdir(parents=True, exist_ok=True)
checks = json.loads(Path('docs/v1.2.0/upgrade-ui-smoke.json').read_text(encoding='utf-8')) if args.resume_ui else []


def run(*cmd, binary=False, input_data=None, timeout=40):
    result = subprocess.run([str(adb), '-s', args.serial, *cmd], input=input_data, capture_output=True, timeout=timeout)
    if result.returncode:
        raise RuntimeError(result.stderr.decode(errors='replace') + result.stdout.decode(errors='replace'))
    return result.stdout if binary else result.stdout.decode('utf-8', errors='replace')


def mark(name):
    checks.append({'check': name, 'passed': True})
    print('PASS ' + name, flush=True)


def start():
    run('shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', '-n', 'com.stash.app/.MainActivity', '-f', '0x10008000')
    time.sleep(1.1)


def dump():
    run('shell', 'uiautomator', 'dump', '--compressed', '/sdcard/stash-v110.xml')
    raw = run('exec-out', 'cat', '/sdcard/stash-v110.xml')
    return ET.fromstring(raw[raw.index('<?xml'):])


def find(label, attr='text', scroll=False):
    for _ in range(9 if scroll else 4):
        tree = dump()
        parents = {child: parent for parent in tree.iter() for child in parent}
        for node in tree.iter('node'):
            if node.get(attr) != label or node.get('enabled') != 'true':
                continue
            while (node.get('bounds') == '[0,0][0,0]' or not node.get('bounds')) and node in parents:
                node = parents[node]
            if node.get('bounds') != '[0,0][0,0]':
                return node
        if scroll:
            run('shell', 'input', 'swipe', '500', '1500', '500', '1000', '550')
        time.sleep(.2)
    raise AssertionError('UI control not found: ' + label)


def tap(label, attr='text', scroll=False):
    node = find(label, attr, scroll)
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
    run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(.25)


def shot(name):
    time.sleep(.3)
    (out / (name + '.png')).write_bytes(run('exec-out', 'screencap', '-p', binary=True))


def share(title, body):
    command = ('am start -W -n com.stash.app/.ShareActivity -a android.intent.action.SEND -t text/plain '
               '--es android.intent.extra.SUBJECT ' + shlex.quote(title) + ' --es android.intent.extra.TEXT ' + shlex.quote(body))
    run('shell', command)
    tap('保存暂存')
    find('新建暂存', 'content-desc')



assert 'sdk' in run('shell','getprop','ro.product.model').lower()
start()
share('GlassMotionPreview','motion-preview-local-only')
find('GlassMotionPreview')
video=Path('docs/v1.2.0/video');video.mkdir(parents=True,exist_ok=True)
rec=subprocess.Popen([adb,'-s',args.serial,'shell','screenrecord','--size','540x1200','--bit-rate','2000000','--time-limit','18','/sdcard/stash-liquid-controls.mp4'],stdout=subprocess.PIPE,stderr=subprocess.PIPE,creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))
time.sleep(.3)
try:
    for label in ['归档','回收站','暂存']:tap(label)
    tap('GlassMotionPreview的更多操作','content-desc')
    tap('归档')
    rec.communicate(timeout=25)
    if rec.returncode != 0:raise RuntimeError('Screen recording failed')
    run('pull','/sdcard/stash-liquid-controls.mp4',str(video/'liquid-controls.mp4'))
    tap('归档');find('GlassMotionPreview')
    (video/'workflow.json').write_text(json.dumps({'emulator':args.serial,'physicalDevice':False,'tabsOperated':True,'archiveCommitted':True,'recording':'liquid-controls.mp4'},ensure_ascii=False,indent=2),encoding='utf-8')
    print('PASS real tab and archive workflow recorded',flush=True)
finally:
    if rec.poll() is None:rec.terminate()
