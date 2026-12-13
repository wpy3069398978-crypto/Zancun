"""ADB UI helpers restricted to disposable emulators. Never targets a personal phone."""
from pathlib import Path
import re,subprocess,time,xml.etree.ElementTree as ET

class Device:
    def __init__(self, serial):
        assert re.fullmatch(r'emulator-\d+',serial), 'Disposable emulator required'
        self.serial=serial
        self.adb=Path.home()/'AppData/Local/Android/Sdk/platform-tools/adb.exe'
        model=self.run('shell','getprop','ro.product.model')
        assert 'sdk' in model.lower(),model
    def run(self,*args,binary=False,timeout=60):
        result=subprocess.run([str(self.adb),'-s',self.serial,*map(str,args)],capture_output=True,timeout=timeout,check=True)
        return result.stdout if binary else result.stdout.decode('utf-8',errors='replace')
    def start(self):
        self.run('shell','am','start','-W','-n','com.stash.app/.MainActivity','-a','android.intent.action.MAIN','-c','android.intent.category.LAUNCHER','-f','0x10008000')
        time.sleep(1)
    def dump(self):
        self.run('shell','uiautomator','dump','--compressed','/sdcard/stash-v130-ui.xml')
        data=self.run('exec-out','cat','/sdcard/stash-v130-ui.xml')
        return ET.fromstring(data[data.index('<?xml'):])
    def node(self,label,attr='text',scroll=False):
        for attempt in range(8 if scroll else 3):
            tree=self.dump()
            for node in tree.iter('node'):
                if node.get(attr)==label and node.get('enabled')=='true' and node.get('bounds')!='[0,0][0,0]':return node
            if scroll:
                w,h=self.size();self.run('shell','input','swipe',w//2,int(h*.72),w//2,int(h*.32),400)
            time.sleep(.2)
        raise AssertionError('Control not found: '+label)
    def tap(self,label,attr='text',scroll=False):
        node=self.node(label,attr,scroll)
        x1,y1,x2,y2=map(int,re.findall(r'\d+',node.get('bounds')))
        self.run('shell','input','tap',(x1+x2)//2,(y1+y2)//2);time.sleep(.3)
    def size(self):
        return tuple(map(int,re.findall(r'(\d+)x(\d+)',self.run('shell','wm','size'))[-1]))
    def shot(self,name):
        path=Path('docs/v1.3.0/screenshots')/(name+'.png');path.parent.mkdir(parents=True,exist_ok=True)
        time.sleep(.3);path.write_bytes(self.run('exec-out','screencap','-p',binary=True));return path
