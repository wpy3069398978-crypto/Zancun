"""UI smoke check on an explicitly selected phone; never resets or uninstalls Stash.

Creates one uniquely named test item, checks process-death persistence, and removes
only that item using the app's trash and permanent-delete confirmation.
"""
import argparse
from pathlib import Path
import json
import re
import subprocess
import time
import uuid
import xml.etree.ElementTree as ET

p = argparse.ArgumentParser()
p.add_argument('serial')
args = p.parse_args()
adb = str(Path.home() / 'AppData/Local/Android/Sdk/platform-tools/adb.exe')
token = uuid.uuid4().hex[:8]
title = 'DeviceProbe_' + token
body = 'phone-persist-check-' + token
results = []
output = Path('docs/test-results/physical-api34')
output.mkdir(parents=True, exist_ok=True)

def run(*command):
    result = subprocess.run([adb, '-s', args.serial, *command], capture_output=True, timeout=30)
    text = result.stdout.decode('utf-8', errors='replace')
    if result.returncode or 'Exception occurred while executing' in text:
        raise RuntimeError('Device command failed: ' + text + result.stderr.decode(errors='replace'))
    return text

size = run('shell', 'wm', 'size')
width, height = map(int, re.search(r'Physical size: (\d+)x(\d+)', size).groups())

def dump():
    run('shell', 'uiautomator', 'dump', '--compressed', '/sdcard/stash-phone-test.xml')
    root = ET.fromstring(run('exec-out', 'cat', '/sdcard/stash-phone-test.xml'))
    if not any(n.get('package') == 'com.stash.app' for n in root.iter('node')):
        raise RuntimeError('Expected Stash in the foreground; stopped without touching another app')
    return root

def tap(value, contains=False, scroll=False):
    for _ in range(10):
        root = dump()
        parents = {c: parent for parent in root.iter() for c in parent}
        nodes = [n for n in root.iter('node') if n.get('class') != 'android.widget.EditText' and
                 (value in n.get('text', '') if contains else value == n.get('text'))]
        for original in reversed(nodes):
            node = original
            while node in parents and node.get('clickable') != 'true':
                node = parents[node]
            bounds = list(map(int, re.findall(r'\d+', node.get('bounds', ''))))
            if node.get('clickable') == 'true' and len(bounds) == 4:
                a,b,c,d = bounds
                if c > a and d > b:
                    run('shell', 'input', 'tap', str((a+c)//2), str((b+d)//2))
                    return
        if scroll:
            run('shell', 'input', 'swipe', str(width//2), str(height*3//4), str(width//2), str(height//3), '300')
        else:
            time.sleep(.2)
    raise AssertionError('UI target not found: ' + value)

def start():
    text = run('shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER',
               '-n', 'com.stash.app/.MainActivity', '-f', '0x10008000')
    if 'Error:' in text: raise RuntimeError(text)

def passed(name):
    results.append({'check': name, 'passed': True})
    print('PASS:', name, flush=True)

try:
    start()
    run('shell', 'am', 'start', '-W', '-n', 'com.stash.app/.ShareActivity', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
        '--es', 'android.intent.extra.SUBJECT', title, '--es', 'android.intent.extra.TEXT', body)
    tap('保存暂存')
    for _ in range(30):
        lines = run('shell', 'dumpsys', 'activity', 'activities').splitlines()
        if any('ResumedActivity' in line and '.MainActivity' in line for line in lines): break
        time.sleep(.2)
    else: raise AssertionError('Save did not finish')
    passed('native touch saves an incoming text share')
    run('shell', 'am', 'force-stop', 'com.stash.app')
    start()
    tap(title, contains=True, scroll=True)
    texts = [n.get('text', '') for n in dump().iter('node')]
    assert any(body in text for text in texts), 'Own saved test body must survive process termination'
    screenshot = subprocess.run([adb, '-s', args.serial, 'exec-out', 'screencap', '-p'], capture_output=True, check=True, timeout=15)
    Path('docs/screenshots/phone-process-persistence.png').write_bytes(screenshot.stdout)
    passed('saved data survives force stop and a new app process')
    # Identity was verified above before performing any deletion.
    tap('移至回收站', scroll=True)
    tap('永久删除', scroll=True)
    root = dump()
    assert any('永久删除' in n.get('text', '') and '1' in n.get('text', '') and '信息' in n.get('text', '') for n in root.iter('node'))
    tap('永久删除')
    start()
    root = dump()
    assert not any(title in n.get('text', '') for n in root.iter('node'))
    passed('only the identified test item is removed through confirmation')
    if any(n.get('text') == '这里暂时空空的。' for n in root.iter('node')):
        passed('final home is empty and ready for personal use')
        screenshot = subprocess.run([adb, '-s', args.serial, 'exec-out', 'screencap', '-p'], capture_output=True, check=True, timeout=15)
        Path('docs/screenshots/phone-home-clean.png').write_bytes(screenshot.stdout)
finally:
    (output / 'native-touch-smoke.json').write_text(json.dumps({'fixtureTitle': title, 'checks': results}, ensure_ascii=False, indent=2), encoding='utf-8')
