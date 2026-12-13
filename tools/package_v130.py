"""Package only the verified V1.3 APK, project source and synthetic test evidence."""
from pathlib import Path
import hashlib,json,re,shutil,subprocess,xml.etree.ElementTree as ET,zipfile
root=Path(__file__).resolve().parent.parent
dist=root/'dist';dist.mkdir(exist_ok=True)
out=root/'docs/v1.3.0';evidence=out/'test-results';evidence.mkdir(parents=True,exist_ok=True)
apk=root/'app/build/outputs/apk/debug/app-debug.apk'
meta=json.loads((apk.parent/'output-metadata.json').read_text(encoding='utf-8'))['elements'][0]
assert meta['versionName']=='1.3.0' and meta['versionCode']==4
manifest=ET.parse(root/'app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml').getroot()
android='{http://schemas.android.com/apk/res/android}'
permissions=[p.get(android+'name') for p in manifest.findall('uses-permission')]
assert not {'android.permission.INTERNET','android.permission.ACCESS_NETWORK_STATE'} & set(permissions)
assert manifest.find('application').get(android+'allowBackup')=='false'
assert json.loads((root/'app/schemas/com.stash.app.data.StashDatabase/1.json').read_text())['database']['version']==1
summary={'version':'1.3.0','versionCode':4,'date':'2026-12-11','physicalDeviceTested':False,'githubPublished':False,'permissions':permissions}
summary['instrumentation']=[]
for api,count in [(26,41),(37,42)]:
    source=root/f'v130-api{api}-tests.log';log=source.read_text(encoding='utf-8-sig')
    assert f'OK ({count} tests)' in log and 'FAILURES!!!' not in log
    assert len(re.findall(r'^INSTRUMENTATION_STATUS_CODE: 0\s*$',log,re.M))==count
    shutil.copy2(source,evidence/f'api{api}-instrumentation.txt')
    summary['instrumentation'].append({'api':api,'passed':count,'total':count,'physicalDevice':False})
image=(root/'v130-api37-image.log').read_text(encoding='utf-8-sig')
assert 'OK (1 test)' in image and 'FAILURES!!!' not in image
shutil.copy2(root/'v130-api37-image.log',evidence/'api37-image-gestures.txt')
summary['imageGestures']={'passed':1,'total':1,'api':37,'physicalDevice':False}
units=[]
for source in (root/'app/build/test-results/testDebugUnitTest').glob('*.xml'):
    suite=ET.parse(source).getroot();assert suite.get('failures')=='0' and suite.get('errors')=='0'
    units.append({'suite':suite.get('name'),'tests':int(suite.get('tests'))})
    shutil.copy2(source,evidence/source.name)
assert sum(s['tests'] for s in units)==16
summary['unit']=units
build=(root/'v130-checks.log').read_text(encoding='utf-8-sig')
assert 'BUILD SUCCESSFUL' in build and ':app:lintDebug' in build and ':app:testDebugUnitTest' in build
shutil.copy2(root/'v130-checks.log',evidence/'build-unit-lint.txt')
shutil.copy2(root/'v130-test-build.log',evidence/'latest-instrumentation-build.txt')
lint=ET.parse(root/'app/build/reports/lint-results-debug.xml').getroot()
assert not any(i.get('severity') in ['Error','Fatal'] for i in lint.findall('issue'))
summary['lint']={'errors':0,'warnings':sum(i.get('severity')=='Warning' for i in lint.findall('issue'))}
shutil.copy2(root/'app/build/reports/lint-results-debug.xml',evidence/'lint.xml')
matrix=json.loads((out/'layout-matrix-all.json').read_text())
assert len(matrix)==8 and all(c['passed'] for c in matrix)
for case in matrix:
    actual=json.loads((out/'layouts'/case['case']/'result.json').read_text())
    if case['cutout']:assert actual['cutoutTopPx']>0
    case['observed']=actual
summary['layoutMatrix']=matrix
for name in ['upgrade','ocr-system-flow']:
    result=json.loads((out/(name+'.json')).read_text(encoding='utf-8'));assert result['passed'];summary[name]=result
summary['renderProof']=json.loads((out/'render-proof/render-proof.json').read_text())
summary['cardTransition']=json.loads((out/'motion-frames/transition-check.json').read_text())
assert summary['cardTransition']['returnTopDeltaPx']==0 and summary['cardTransition']['returnLeftDeltaPx']==0
video=out/'video/liquid-swipe-and-pages.mp4'
assert video.stat().st_size>100_000 and b'ftyp' in video.read_bytes()[:32]
localization=subprocess.run(['python',str(root/'tools/check_localization.py')],capture_output=True,text=True,check=True)
(evidence/'localization.txt').write_text(localization.stdout,encoding='utf-8')
summary['localization']=localization.stdout.strip()
signer=Path.home()/'AppData/Local/Android/Sdk/build-tools/36.0.0/apksigner.bat'
certs=[]
for path in [dist/'Stash-1.2.0-debug.apk',apk]:
    result=subprocess.run([str(signer),'verify','--print-certs',str(path)],capture_output=True,text=True,check=True)
    certs.append(re.search(r'certificate SHA-256 digest: (\w+)',result.stdout).group(1))
assert certs[0]==certs[1]
summary['signingCertificateSha256']=certs[1]
summary['apkSha256']=hashlib.sha256(apk.read_bytes()).hexdigest();summary['apkBytes']=apk.stat().st_size
summary['apkGrowthFromV12Bytes']=apk.stat().st_size-(dist/'Stash-1.2.0-debug.apk').stat().st_size
with zipfile.ZipFile(apk) as z:
    summary['nativeArchitectures']=sorted({p.split('/')[1] for p in z.namelist() if p.startswith('lib/')})
assert len(summary['nativeArchitectures'])==4
(evidence/'summary.json').write_text(json.dumps(summary,ensure_ascii=False,indent=2),encoding='utf-8')
(evidence/'signature.txt').write_text('V1.2 and V1.3 APK signing certificates match.\nSHA-256: '+certs[1]+'\n',encoding='utf-8')
delivered=dist/'Stash-1.3.0-debug.apk';shutil.copy2(apk,delivered)
names=['.gitignore','.gitattributes','build.gradle.kts','settings.gradle.kts','gradle.properties','gradlew','gradlew.bat','README.md','CHANGELOG.md','app/build.gradle.kts','app/proguard-rules.pro']
files=[root/p for p in names]
for folder in ['app/src','app/schemas','gradle','docs','tools']:
    files += [p for p in (root/folder).rglob('*') if p.is_file() and '__pycache__' not in p.parts and p.suffix not in ['.pyc','.log']]
files=sorted(set(files))
assert (out/'REPORT.md') in files
(root/'docs/PROJECT_FILES.md').write_text('# 完整项目文件目录\n\n不含构建缓存、本机配置、签名私钥、个人数据库或dist二进制。\n\n```text\n'+'\n'.join(p.relative_to(root).as_posix() for p in files)+'\n```\n',encoding='utf-8')
archive=dist/'Stash-1.3.0-source.zip'
with zipfile.ZipFile(archive,'w',zipfile.ZIP_DEFLATED) as z:
    for file in files:
        assert file.name!='local.properties' and file.suffix not in ['.jks','.keystore','.db','.sqlite','.pem','.key','.p12','.pfx']
        z.write(file,'Stash/'+file.relative_to(root).as_posix())
with zipfile.ZipFile(archive) as z:
    assert z.testzip() is None
    for needed in ['gradle/wrapper/gradle-wrapper.jar','app/src/main/java/com/stash/app/OcrEngine.kt','app/src/main/res/values-zh/strings.xml','app/schemas/com.stash.app.data.StashDatabase/1.json']:
        assert 'Stash/'+needed in z.namelist()
(dist/'SHA256SUMS-1.3.0.txt').write_text(''.join(hashlib.sha256(p.read_bytes()).hexdigest()+'  '+p.name+'\n' for p in [delivered,archive]),encoding='ascii')
(dist/'README-1.3.0.md').write_text('# 暂存 Stash V1.3.0\n\nAndroid8及以上的通用Debug测试包。与V1.2签名一致，直接覆盖安装保留数据，不要先卸载。\n\n包含离线中英OCR、双语切换、自适应布局、左滑操作和米白玻璃。内置字体、模型及4种CPU架构，APK约'+f'{apk.stat().st_size/1024/1024:.2f}'+'MiB。OCR结果需校对。\n\n源码ZIP含完整工程、改动说明和测试证据。16项单元测试、API26的41项及API37的42项仪器测试、8组布局流程及额外图片手势通过，另有V1.2覆盖升级和系统选图OCR验证。\n\n本轮未安装个人手机、未做真机测试、未发布GitHub。详见源码包docs/v1.3.0/REPORT.md。\n',encoding='utf-8')
print(f'PASS packaged {len(files)} project/evidence files; APK {apk.stat().st_size} bytes; source ZIP {archive.stat().st_size} bytes')
print((dist/'SHA256SUMS-1.3.0.txt').read_text(),end='')
