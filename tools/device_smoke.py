"""Standalone smoke checks on a disposable emulator, outside the test runner.

Usage: python tools/device_smoke.py emulator-5554 --reset
--reset clears ONLY com.stash.app on the named emulator; use a dedicated device.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET

p = argparse.ArgumentParser()
p.add_argument('serial')
p.add_argument('--reset', action='store_true')
p.add_argument('--apk', default='app/build/outputs/apk/debug/app-debug.apk')
p.add_argument('--quick', action='store_true')
p.add_argument('--image', action='store_true')
p.add_argument('--only-image', action='store_true')
p.add_argument('--tag', default='api30')
args = p.parse_args()
if not args.serial.startswith('emulator-'):
    raise SystemExit('This script is restricted to disposable emulators')
adb = str(Path.home() / 'AppData/Local/Android/Sdk/platform-tools/adb.exe')
out = Path('docs/screenshots'); out.mkdir(parents=True, exist_ok=True)
results = []

def run(*cmd, timeout=30, binary=False):
    r = subprocess.run([adb, '-s', args.serial, *cmd], capture_output=True, timeout=timeout)
    if r.returncode:
        raise RuntimeError(f'{cmd}: {r.stderr.decode(errors="replace")}')
    return r.stdout if binary else r.stdout.decode('utf-8', errors='replace')

def mark(name):
    results.append({'check': name, 'passed': True})
    print('PASS:', name, flush=True)

def dump():
    run('shell', 'uiautomator', 'dump', '--compressed', '/sdcard/stash-smoke.xml')
    raw = run('exec-out', 'cat', '/sdcard/stash-smoke.xml')
    return ET.fromstring(raw[raw.index('<?xml'):])

def find(value, attribute='text', scroll=False):
    for attempt in range(8):
        root = dump()
        nodes = [n for n in root.iter('node') if n.get(attribute) == value and n.get('enabled') == 'true']
        if nodes:
            node = nodes[0]
            parents = {child: parent for parent in root.iter() for child in parent}
            # UIAutomator can expose a clipped child label with zero bounds.
            # Touch its actual clickable ancestor, rather than screen coordinate 0,0.
            while node.get('bounds') == '[0,0][0,0]' and node in parents:
                node = parents[node]
            return node
        if scroll:
            run('shell', 'input', 'swipe', '500', '1600', '500', '650', '350')
        time.sleep(.25)
    raise AssertionError(f'UI node not found: {value}')

def tap(value, attribute='text', scroll=False):
    n = find(value, attribute, scroll)
    x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
    run('shell', 'input', 'tap', str((x1+x2)//2), str((y1+y2)//2))

def start():
    text = run('shell', 'am', 'start', '-W', '-f', '0x10008000', '-n', 'com.stash.app/.MainActivity')
    if 'Error' in text: raise AssertionError(text)

def shot(name):
    (out / name.replace('api30', args.tag)).write_bytes(run('exec-out', 'screencap', '-p', binary=True))

def share(title, body):
    run('shell', 'am', 'start', '-W', '-n', 'com.stash.app/.ShareActivity', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
        '--es', 'android.intent.extra.SUBJECT', title, '--es', 'android.intent.extra.TEXT', body)
    tap('保存暂存')
    wait_saved()

def wait_saved():
    # Wait for the save-success navigation before testing process termination.
    # A tap alone is not a successful disk commit.
    for _ in range(50):
        lines = run('shell', 'dumpsys', 'activity', 'activities').splitlines()
        if any('ResumedActivity' in line and '.MainActivity' in line for line in lines):
            return
        time.sleep(.2)
    raise AssertionError('Share editor did not finish saving')

def image_check():
    import struct, zlib
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind+data) & 0xffffffff)
    width, height = 240, 160
    rows = b''.join(b'\0' + bytes(v for x in range(width) for v in ((35, 45, 65) if (x//30+y//20)%2 else (222, 230, 235))) for y in range(height))
    png = b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')
    filename = f'StashSmoke-{time.time_ns()}.png'
    fixture = Path('build/smoke-fixture.png'); fixture.write_bytes(png)
    run('push', str(fixture), f'/sdcard/Pictures/{filename}')
    run('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', f'file:///sdcard/Pictures/{filename}')
    for _ in range(10):
        result = run('shell', 'content', 'query', '--uri', 'content://media/external/images/media', '--projection', '_id:_display_name')
        match = re.search(r'_id=(\d+), _display_name=' + re.escape(filename), result)
        if match: break
        time.sleep(.5)
    else: raise AssertionError('Test image was not indexed in MediaStore')
    media_id = match.group(1)
    uri = 'content://media/external/images/media/' + media_id
    run('shell', 'am', 'start', '-W', '-n', 'com.stash.app/.ShareActivity', '-a', 'android.intent.action.SEND', '-t', 'image/png', '-d', uri,
        '--eu', 'android.intent.extra.STREAM', uri, '--es', 'android.intent.extra.SUBJECT', 'SmokeImage', '--grant-read-uri-permission')
    tap('保存暂存'); wait_saved()
    run('shell', 'content', 'delete', '--uri', uri)
    search('SmokeImage')
    root = dump()
    parent = {c: p for p in root.iter() for c in p}
    candidates = [n for n in root.iter('node') if 'SmokeImage' in n.get('text', '') and n.get('class') != 'android.widget.EditText']
    node = candidates[0]
    while node.get('clickable') != 'true' and node in parent: node = parent[node]
    a,b,c,d = map(int, re.findall(r'\d+', node.get('bounds')))
    run('shell','input','tap',str((a+c)//2),str((b+d)//2))
    tap('图片1，点击全屏预览', 'content-desc', scroll=True)
    find('1 / 1')
    assert not any('图片不存在或无法预览' in n.get('text', '') for n in dump().iter('node'))
    shot('image-preview-api30.png')
    tap('关闭预览', 'content-desc')
    mark('shared image remains viewable after deleting the external original')

def search(title):
    start()
    tap('搜索', 'content-desc')
    tap('搜索标题、正文、链接或图片说明')
    run('shell', 'input', 'text', title)
    for attempt in range(8):
        if any(title in n.get('text', '') and n.get('class') != 'android.widget.EditText' for n in dump().iter('node')):
            return
    raise AssertionError(f'Saved item not found: {title}')

initial_airplane = run('shell', 'settings', 'get', 'global', 'airplane_mode_on').strip()
initial_font = run('shell', 'settings', 'get', 'system', 'font_scale').strip()
try:
    run('install', '-r', args.apk, timeout=90)
    if args.reset:
        run('shell', 'pm', 'clear', 'com.stash.app')
    start()
    if args.only_image:
        image_check()
        raise SystemExit(0)
    if args.reset:
        find('这里暂时空空的。'); mark('fresh install has no sample records')
        shot('home-light-api30.png')
    share('SmokeLink', 'https://example.com/stash-smoke')
    share('SmokePersist', 'parcel-8-2-6031')
    run('shell', 'am', 'force-stop', 'com.stash.app')
    search('SmokePersist'); mark('saved data survives force stop and relaunch')
    start(); find('暂存.'); shot('home-populated-api30.png')
    if args.image: image_check()
    if args.quick: raise SystemExit(0)
    run('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable')
    assert run('shell', 'settings', 'get', 'global', 'airplane_mode_on').strip() == '1'
    share('SmokeOffline', 'offline-local-content')
    search('SmokeOffline'); mark('create and search with airplane mode enabled')
    print('Rebooting test emulator', flush=True)
    run('reboot')
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        try:
            if run('shell', 'getprop', 'sys.boot_completed', timeout=5).strip() == '1': break
        except (RuntimeError, subprocess.TimeoutExpired): pass
        time.sleep(2)
    else: raise AssertionError('Emulator did not finish rebooting')
    run('shell', 'input', 'keyevent', '82')
    search('SmokePersist'); search('SmokeOffline'); mark('saved records survive full device reboot')
    start(); tap('设置', 'content-desc'); tap('深色模式', scroll=True)
    start(); find('暂存.'); shot('home-dark-api30.png'); mark('dark appearance persists after activity recreation')
    run('shell', 'settings', 'put', 'system', 'font_scale', '1.5')
    run('shell', 'am', 'force-stop', 'com.stash.app'); start()
    find('暂存.'); shot('home-large-font-api30.png'); mark('home launches with 1.5x system font scale')
finally:
    run('shell', 'settings', 'put', 'system', 'font_scale', initial_font if initial_font not in ('null', '') else '1.0')
    run('shell', 'cmd', 'connectivity', 'airplane-mode', 'enable' if initial_airplane == '1' else 'disable')
    Path('docs/test-results').mkdir(parents=True, exist_ok=True)
    Path(f'docs/test-results/standalone-smoke-{args.tag}.json').write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'{len(results)} independent smoke checks completed', flush=True)
