"""Exercise actual Android windows, not scaled mockups. Disposable emulator only."""
import argparse,io,json,tarfile,time,re
from pathlib import Path
from v130_device import Device

p=argparse.ArgumentParser();p.add_argument('serial');p.add_argument('--case');args=p.parse_args()
d=Device(args.serial)
cases=[
    ('small-zh','480x852','240','1.0','zh',False),
    ('regular-en','720x1600','320','1.0','en',False),
    ('tall-cutout-zh','540x1440','240','1.3','zh','tall'),
    ('large-en','1236x2745','480','1.0','en',False),
    ('wide-en','1200x1920','320','1.0','en',False),
    ('landscape-en','1200x540','240','1.0','en',False),
    ('large-font-en','720x1600','320','2.0','en',False),
    ('hole-en','1080x2400','420','1.0','en','hole'),
]
if args.case:cases=[c for c in cases if c[0]==args.case]
assert cases
out=Path('docs/v1.3.0');out.mkdir(parents=True,exist_ok=True)
logs=out/'test-results';logs.mkdir(exist_ok=True)
results=[]
try:
    for name,size,dpi,font,language,cutout in cases:
        d.run('shell','am','force-stop','com.stash.app')
        d.run('shell','wm','size',size);d.run('shell','wm','density',dpi)
        d.run('shell','settings','put','system','font_scale',font)
        if cutout:
            d.run('shell','cmd','overlay','enable-exclusive','--category','com.android.internal.display.cutout.emulation.'+cutout)
            applied=False
            for _ in range(20):
                match=re.search(r'mDisplayCutout=DisplayCutout\{insets=Rect\(0, (\d+)',d.run('shell','dumpsys','window','displays'))
                if match and int(match.group(1))>0:applied=True;break
                time.sleep(.3)
            assert applied,'The emulator did not apply a real display cutout'

        time.sleep(1)
        print('RUN',name,size,dpi,font,language,flush=True)
        log=d.run('shell','am','instrument','-w','-r','-e','class','com.stash.app.V130LayoutTest','-e','case',name,'-e','language',language,'com.stash.app.test/androidx.test.runner.AndroidJUnitRunner',timeout=180)
        (logs/(name+'.txt')).write_text(log,encoding='utf-8')
        passed='OK (1 test)' in log and 'FAILURES!!!' not in log
        results.append({'case':name,'pixels':size,'density':int(dpi),'fontScale':float(font),'language':language,'cutout':cutout,'passed':passed})
        (out/('layout-matrix-'+(args.case or 'all')+'.json')).write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
        if not passed:raise AssertionError('Layout failed: '+name+'; see '+str(logs/(name+'.txt')))
        data=d.run('exec-out','run-as','com.stash.app','tar','-cf','-','files/v130-layout/'+name,binary=True)
        with tarfile.open(fileobj=io.BytesIO(data)) as archive:
            for member in archive.getmembers():
                if member.isfile():
                    dest=out/'layouts'/name/Path(member.name).name;dest.parent.mkdir(parents=True,exist_ok=True)
                    dest.write_bytes(archive.extractfile(member).read())
        if cutout:
            assert json.loads((out/'layouts'/name/'result.json').read_text())['cutoutTopPx']>0
            d.run('shell','cmd','overlay','disable','com.android.internal.display.cutout.emulation.'+cutout)
        (out/('layout-matrix-'+(args.case or 'all')+'.json')).write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
        assert passed,'Layout failed: '+name+'; see '+str(logs/(name+'.txt'))
        print('PASS',name,flush=True)
finally:
    d.run('shell','wm','size','reset');d.run('shell','wm','density','reset')
    d.run('shell','settings','put','system','font_scale','1.0')
    d.run('shell','cmd','overlay','disable','com.android.internal.display.cutout.emulation.tall')
    d.run('shell','cmd','overlay','disable','com.android.internal.display.cutout.emulation.hole')
