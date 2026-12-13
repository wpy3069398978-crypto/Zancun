"""Record real UI actions on a disposable emulator with owned preview content."""
from pathlib import Path
import argparse,json,re,shlex,subprocess,time
from v130_device import Device
p=argparse.ArgumentParser();p.add_argument('serial');args=p.parse_args();d=Device(args.serial)
d.run('shell','cmd','locale','set-app-locales','com.stash.app','--user','0','--locales','zh')
d.start()
for title,body in [('取件提醒','取件码 8-2-6031，今晚回家时领取。'),('阅读笔记','把现在需要的信息存下来，读完后再整理。')]:
    command='am start -W -n com.stash.app/.ShareActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '+shlex.quote(title)+' --es android.intent.extra.TEXT '+shlex.quote(body)
    d.run('shell',command);d.tap('保存暂存');d.start()
node=d.node('取件提醒',scroll=True);y=sum(map(int,re.findall(r'\d+',node.get('bounds'))[1::2]))//2
w,h=d.size()
out=Path('docs/v1.3.0/video');out.mkdir(parents=True,exist_ok=True)
record=subprocess.Popen([str(d.adb),'-s',d.serial,'shell','screenrecord','--time-limit','28','--size','540x1200','--bit-rate','2000000','/sdcard/stash-v130-motion.mp4'],stdout=subprocess.PIPE,stderr=subprocess.PIPE)
time.sleep(.6)
d.run('shell','input','swipe',int(w*.8),y,int(w*.64),y,500);time.sleep(.25);d.shot('swipe-partial')
d.run('shell','input','swipe',int(w*.64),y,int(w*.10),y,400);time.sleep(.3);d.shot('swipe-full')
tree=d.dump();choices=[]
for n in tree.iter('node'):
    if n.get('text')=='归档':
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
        if (y1+y2)/2<h*.75:choices.append(((x1+x2)//2,(y1+y2)//2))
assert choices,'Trailing archive action was not visible'
d.run('shell','input','tap',*choices[0]);time.sleep(.8)
d.tap('归档');d.shot('archive-after-swipe')
d.tap('暂存');d.tap('设置','content-desc');d.tap('语言 Language');time.sleep(.5);d.tap('取消');d.tap('返回','content-desc')
record.communicate(timeout=40)
assert record.returncode==0
d.run('pull','/sdcard/stash-v130-motion.mp4',out/'liquid-swipe-and-pages.mp4')
(out/'workflow.json').write_text(json.dumps({'device':d.serial,'physicalDevice':False,'ownedFixtures':True,'partialAndFullSwipe':True,'explicitArchive':True,'settingsAndDialog':True},ensure_ascii=False,indent=2),encoding='utf-8')
print('PASS native swipe, archive, navigation and dialog recorded',flush=True)
