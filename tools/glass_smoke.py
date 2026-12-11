"""Liquid glass upgrade and UI evidence. DESTRUCTIVE to com.stash.app on a disposable emulator only.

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


def snapshot(edit=False):
    # Stop all writers, copy DB+WAL together, checkpoint locally. No live DB surgery.
    run('shell', 'am', 'force-stop', 'com.stash.app')
    with tempfile.TemporaryDirectory(prefix='stash-v110-') as directory:
        dbfile = Path(directory) / 'stash.db'
        for suffix in ['', '-wal', '-shm']:
            remote = 'databases/stash.db' + suffix
            exists = run('shell', 'run-as', 'com.stash.app', 'ls', 'databases')
            if 'stash.db' + suffix in exists.split():
                Path(str(dbfile)+suffix).write_bytes(run('exec-out', 'run-as', 'com.stash.app', 'cat', remote, binary=True))
        with closing(sqlite3.connect(dbfile)) as db:
            db.execute('PRAGMA wal_checkpoint(TRUNCATE)')
            if edit:
                now = int(time.time()*1000)
                db.execute("UPDATE items SET status='ARCHIVED', archivedAt=? WHERE title='旅行清单'", (now,))
                db.execute("UPDATE items SET status='TRASHED', previousStatus='ACTIVE', deletedAt=? WHERE title='历史回收站'", (now-500*86400000,))
                db.commit()
            rows = db.execute('SELECT id,title,content,status,deletedAt,expiresAt FROM items ORDER BY id').fetchall()
            db.execute('PRAGMA wal_checkpoint(TRUNCATE)')
        if edit:
            run('push', str(dbfile), '/data/local/tmp/stash-v110.db')
            run('shell', 'run-as', 'com.stash.app', 'cp', '/data/local/tmp/stash-v110.db', 'databases/stash.db')
            run('shell', 'run-as', 'com.stash.app', 'rm', '-f', 'databases/stash.db-wal', 'databases/stash.db-shm')
            run('shell', 'rm', '/data/local/tmp/stash-v110.db')
    return rows



def tap_cleanup_switch():
    find('回收站自动清理', scroll=True)
    tree = dump()
    switches = [n for n in tree.iter('node') if n.get('checkable') == 'true' and n.get('checked') == 'false']
    # Select the switch in the data section, nearest to the cleanup label's vertical center.
    label = find('回收站自动清理')
    a,b,c,d = map(int,re.findall(r'\d+',label.get('bounds')))
    y=(b+d)//2
    chosen=min(switches,key=lambda n:abs((int(re.findall(r'\d+',n.get('bounds'))[1])+int(re.findall(r'\d+',n.get('bounds'))[3]))//2-y))
    a,b,c,d=map(int,re.findall(r'\d+',chosen.get('bounds')))
    run('shell','input','tap',str((a+c)//2),str((b+d)//2))
    tap('同意并开启')

assert 'sdk' in run('shell', 'getprop', 'ro.product.model').lower()
old_scale = run('shell', 'settings', 'get', 'system', 'font_scale').strip()
try:
    if not args.resume_ui:
        run('install', '-r', '-d', 'dist/Stash-1.1.0-debug.apk')
        run('shell', 'pm', 'clear', 'com.stash.app')
        start()
        tap('暂不开启')
        share('取件信息', 'Parcel 8-2-6031')
        share('旅行清单', 'Passport / tickets / charger')
        share('历史回收站', 'Historical trash retained during upgrade')
        baseline = snapshot(edit=True)
        assert len(baseline) == 3
        start(); shot('before-home-light')
        tap('取件信息'); shot('before-detail-light')
        run('shell', 'input', 'keyevent', '4')
        tap('设置', 'content-desc'); shot('before-settings-light')
        run('install', '-r', 'app/build/outputs/apk/debug/app-debug.apk')
        start(); shot('after-upgrade-home')
        assert snapshot() == baseline
        mark('V1.1 to V1.2 in-place upgrade preserves all fixture fields with existing cleanup setting')
        start(); tap('设置', 'content-desc'); tap_cleanup_switch()
        run('shell', 'input', 'keyevent', '4'); tap('回收站'); find('剩余30天'); shot('after-trash-protected')
        assert snapshot() == baseline
        mark('500-day-old trash survives consent and entering trash with 30-day grace')
    start(); shot('after-home-light')
    tap('搜索', 'content-desc'); tap('搜索标题、正文、链接或图片说明'); run('shell', 'input', 'text', 'Parcel')
    find('取件信息'); shot('after-search-keyboard')
    run('shell', 'input', 'keyevent', '4'); tap('返回', 'content-desc')
    tap('取件信息'); shot('after-detail-light')
    tap('更多操作', 'content-desc'); find('分享内容'); shot('after-detail-menu')
    run('shell', 'input', 'keyevent', '4')
    tap('返回', 'content-desc')
    tap('设置', 'content-desc'); shot('after-settings-light')
    tap('存储空间', scroll=True)
    find('暂存附件'); shot('after-storage-light')
    tap('管理回收站', scroll=True); find('回收站.'); mark('Storage management links open real destinations')
    tap('暂存'); tap('新建暂存', 'content-desc'); tap('有效期', scroll=True)
    find('30分钟'); shot('after-expiry-options')
    tap('自定义日期与时间'); find('使用此时间'); shot('after-calendar-light')
    tap('取消')
    tap('30分钟'); tap('正文内容', scroll=True); run('shell', 'input', 'text', 'keyboard-test')
    time.sleep(.6); find('保存暂存'); shot('after-editor-keyboard')
    mark('Keyboard-visible editor keeps save action accessible')
    # Leave only this synthetic draft; it is reset with the disposable fixture app.
    run('shell', 'input', 'keyevent', '4'); tap('返回', 'content-desc'); tap('保留草稿并离开')
    draft_label = next(n.get('text') for n in dump().iter('node') if n.get('text','').startswith('未完成草稿 · '))
    tap(draft_label); find('未完成草稿'); shot('after-drafts')
    tap('返回', 'content-desc')
    tap('设置', 'content-desc'); tap('深色模式', scroll=True)
    run('shell', 'input', 'keyevent', '4'); shot('after-home-dark')
    tap('设置', 'content-desc'); tap('存储空间', scroll=True); shot('after-storage-dark')
    tap('返回', 'content-desc'); tap('返回', 'content-desc')
    tap('新建暂存', 'content-desc'); tap('有效期', scroll=True); tap('自定义日期与时间'); find('使用此时间'); shot('after-calendar-dark')
    tap('取消'); tap('取消'); tap('返回', 'content-desc')
    tap('设置', 'content-desc'); tap('浅色模式', scroll=True)
    run('shell', 'input', 'keyevent', '4')
    run('shell', 'settings', 'put', 'system', 'font_scale', '1.5')
    run('shell', 'am', 'force-stop', 'com.stash.app'); start(); shot('after-home-large-font')
    tap('新建暂存', 'content-desc'); tap('有效期', scroll=True); find('30分钟'); shot('after-expiry-large-font')
    tap('30分钟'); shot('after-editor-large-font')
    mark('1.5x system font: home, editor, and scrollable duration dialog operate')
finally:
    run('shell', 'settings', 'put', 'system', 'font_scale', old_scale if old_scale != 'null' else '1.0')
    Path('docs/v1.2.0').mkdir(parents=True, exist_ok=True)
    Path('docs/v1.2.0/upgrade-ui-smoke.json').write_text(json.dumps(checks, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(checks, ensure_ascii=False), flush=True)
