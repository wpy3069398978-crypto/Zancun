"""Verify V1.2 -> V1.3 with owned fixtures. Disposable emulator only."""
from pathlib import Path
import hashlib,json,shlex,sqlite3,time
from v130_device import Device
import argparse
p=argparse.ArgumentParser();p.add_argument('serial');args=p.parse_args();d=Device(args.serial)
folder=Path('app/build/v130-upgrade');folder.mkdir(parents=True,exist_ok=True)
def snapshot(name):
    d.run('shell','am','force-stop','com.stash.app')
    dest=folder/name;dest.mkdir(exist_ok=True)
    for item in d.run('shell','run-as','com.stash.app','ls','databases').split():
        if item in ['stash.db','stash.db-wal','stash.db-shm']:(dest/item).write_bytes(d.run('exec-out','run-as','com.stash.app','cat','databases/'+item,binary=True))
    with sqlite3.connect(dest/'stash.db') as db:
        db.row_factory=sqlite3.Row
        records=[dict(row) for row in db.execute('SELECT * FROM items ORDER BY id')]
        drafts=[dict(row) for row in db.execute('SELECT * FROM drafts ORDER BY id')]
        attachments=[dict(row) for row in db.execute('SELECT * FROM attachments ORDER BY id')]
    prefs={}
    for item in d.run('shell','run-as','com.stash.app','ls','files/datastore').split():
        if item.startswith('stash_'):prefs[item]=hashlib.sha256(d.run('exec-out','run-as','com.stash.app','cat','files/datastore/'+item,binary=True)).hexdigest()
    return {'records':records,'drafts':drafts,'attachments':attachments,'preferencesSha256':prefs}
d.run('shell','am','force-stop','com.stash.app')
assert 'Success' in d.run('install','-r','-d','dist/Stash-1.2.0-debug.apk')
d.start()
for title in ['Upgrade active','Upgrade archive','Upgrade trash']:
    command='am start -W -n com.stash.app/.ShareActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '+shlex.quote(title)+' --es android.intent.extra.TEXT '+shlex.quote('Owned V1.2 to V1.3 fixture, preserve all fields')
    d.run('shell',command);d.tap('保存暂存');d.start()
for title,action in [('Upgrade archive','归档'),('Upgrade trash','移至回收站')]:
    d.tap(title+'的更多操作','content-desc',scroll=True);d.tap(action)
    time.sleep(.4)
before=snapshot('before')
assert {row['status'] for row in before['records']}=={'ACTIVE','ARCHIVED','TRASHED'}
installedBefore=d.run('shell','dumpsys','package','com.stash.app')
assert 'versionName=1.2.0' in installedBefore
assert 'Success' in d.run('install','-r','app/build/outputs/apk/debug/app-debug.apk')
d.start();d.shot('v12-to-v13-upgrade')
after=snapshot('after')
assert before==after,'Data or existing preferences changed after upgrade and launch'
installedAfter=d.run('shell','dumpsys','package','com.stash.app')
assert 'versionName=1.3.0' in installedAfter
out=Path('docs/v1.3.0/upgrade.json')
out.write_text(json.dumps({'passed':True,'device':args.serial,'physicalDevice':False,'from':'1.2.0','to':'1.3.0','fixtureStates':['ACTIVE','ARCHIVED','TRASHED'],'records':len(after['records']),'drafts':len(after['drafts']),'attachments':len(after['attachments']),'databaseFieldsUnchanged':True,'existingPreferencesUnchanged':True,'preferencesSha256':after['preferencesSha256']},ensure_ascii=False,indent=2),encoding='utf-8')
print('PASS V1.2 -> V1.3: all 3 states, full database fields and existing preference bytes preserved',flush=True)
