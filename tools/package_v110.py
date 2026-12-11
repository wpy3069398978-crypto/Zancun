"""Package V1.1 only after checking its own evidence. Never reuses V1.0 result counts."""
from pathlib import Path
import hashlib
import json
import re
import shutil
import subprocess
import xml.etree.ElementTree as ET
import zipfile

root = Path(__file__).resolve().parent.parent
dist = root / 'dist'
dist.mkdir(exist_ok=True)
report = root / 'docs/v1.1.0/test-results'
report.mkdir(parents=True, exist_ok=True)
apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
metadata = json.loads((apk.parent / 'output-metadata.json').read_text(encoding='utf-8'))
assert metadata['elements'][0]['versionName'] == '1.1.0'
assert metadata['elements'][0]['versionCode'] == 2
manifest = (root / 'app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml').read_text(encoding='utf-8')
assert 'android.permission.INTERNET' not in manifest
assert 'android:allowBackup="false"' in manifest

checks = {'version': '1.1.0', 'versionCode': 2, 'date': '2026-12-11', 'instrumentation': [], 'unit': []}
for serial, api in [('emulator-5554', 37), ('emulator-5556', 26)]:
    source = root / f'v110-{serial}-final-tests.log'
    text = source.read_text(encoding='utf-8-sig')
    assert 'OK (30 tests)' in text and 'FAILURES!!!' not in text and 'INSTRUMENTATION_FAILED' not in text
    assert len(re.findall(r'^INSTRUMENTATION_STATUS_CODE: 0\s*$', text, re.M)) == 30
    shutil.copy2(source, report / f'api{api}-instrumentation.txt')
    checks['instrumentation'].append({'device': serial, 'api': api, 'tests': 30, 'passed': 30, 'physicalDevice': False})
image = (root / 'v110-emulator-5554-image-test.log').read_text(encoding='utf-8-sig')
assert 'OK (1 test)' in image and 'FAILURES!!!' not in image
shutil.copy2(root / 'v110-emulator-5554-image-test.log', report / 'api37-image-gestures.txt')
checks['imageGesture'] = {'api': 37, 'tests': 1, 'passed': 1, 'physicalDevice': False}
for source in (root / 'app/build/test-results/testDebugUnitTest').glob('*.xml'):
    suite = ET.parse(source).getroot()
    assert suite.get('failures') == '0' and suite.get('errors') == '0'
    checks['unit'].append({'suite': suite.get('name'), 'tests': int(suite.get('tests')), 'passed': int(suite.get('tests'))})
    shutil.copy2(source, report / source.name)
assert sum(x['tests'] for x in checks['unit']) == 14
build = (root / 'v110-final-checks.log').read_text(encoding='utf-8-sig')
assert 'BUILD SUCCESSFUL' in build and ':app:lintDebug' in build and ':app:testDebugUnitTest' in build
shutil.copy2(root / 'v110-final-checks.log', report / 'build-unit-lint.txt')
lint = ET.parse(root / 'app/build/reports/lint-results-debug.xml').getroot()
assert not any(i.get('severity') in ['Error', 'Fatal'] for i in lint.findall('issue'))
checks['lint'] = {'errors': 0, 'warnings': sum(i.get('severity') == 'Warning' for i in lint.findall('issue'))}
shutil.copy2(root / 'app/build/reports/lint-results-debug.xml', report / 'lint.xml')
smoke = json.loads((root / 'docs/v1.1.0/upgrade-ui-smoke.json').read_text(encoding='utf-8'))
assert len(smoke) == 5 and all(c['passed'] for c in smoke)
checks['nativeSmoke'] = smoke

signer = Path.home() / 'AppData/Local/Android/Sdk/build-tools/36.0.0/apksigner.bat'
certs = []
for path in [dist / 'Stash-1.0.0-debug.apk', apk]:
    result = subprocess.run([str(signer), 'verify', '--print-certs', str(path)], capture_output=True, text=True, check=True)
    cert = re.search(r'certificate SHA-256 digest: (\w+)', result.stdout).group(1)
    certs.append(cert)
assert certs[0] == certs[1]
checks['signingCertificateSha256'] = certs[1]
(report / 'signature.txt').write_text('V1.0 and V1.1 APK signatures verified.\nCertificate SHA-256: ' + certs[1] + '\nSame package and signing identity; no uninstall required.\n', encoding='utf-8')
checks['apkSha256'] = hashlib.sha256(apk.read_bytes()).hexdigest()
checks['apkBytes'] = apk.stat().st_size
(report / 'summary.json').write_text(json.dumps(checks, ensure_ascii=False, indent=2), encoding='utf-8')
delivered = dist / 'Stash-1.1.0-debug.apk'
shutil.copy2(apk, delivered)

names = ['.gitignore', '.gitattributes', 'build.gradle.kts', 'settings.gradle.kts', 'gradle.properties', 'gradlew', 'gradlew.bat', 'README.md', 'CHANGELOG.md', 'app/build.gradle.kts', 'app/proguard-rules.pro']
files = [root / n for n in names]
for name in ['app/src', 'app/schemas', 'gradle', 'docs', 'tools']:
    files += [p for p in (root / name).rglob('*') if p.is_file() and '__pycache__' not in p.parts and p.suffix not in ['.pyc', '.log']]
files = sorted(set(files))
(root / 'docs/PROJECT_FILES.md').write_text('# 完整项目文件目录\n\n源码包不含构建缓存、本机配置、签名私钥、个人数据或dist二进制。\n\n```text\n' + '\n'.join(p.relative_to(root).as_posix() for p in files) + '\n```\n', encoding='utf-8')
archive = dist / 'Stash-1.1.0-source.zip'
with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED) as zip:
    for file in files:
        assert file.name != 'local.properties' and file.suffix not in ['.jks', '.keystore', '.db', '.key', '.pem']
        zip.write(file, 'Stash/' + file.relative_to(root).as_posix())
with zipfile.ZipFile(archive) as zip:
    assert zip.testzip() is None
    assert 'Stash/app/schemas/com.stash.app.data.StashDatabase/1.json' in zip.namelist()
    assert 'Stash/gradle/wrapper/gradle-wrapper.jar' in zip.namelist()
sums = '\n'.join(hashlib.sha256(p.read_bytes()).hexdigest() + '  ' + p.name for p in [delivered, archive]) + '\n'
(dist / 'SHA256SUMS-1.1.0.txt').write_text(sums, encoding='ascii')
(dist / 'README-1.1.0.md').write_text('''# 暂存 Stash 1.1.0 交付包

- Stash-1.1.0-debug.apk：Android 8.0及以上；与V1.0相同Debug签名，可直接覆盖安装。
- Stash-1.1.0-source.zip：完整Android Studio源码、更新说明、测试证据及截图。
- SHA256SUMS-1.1.0.txt：两个文件的SHA-256。

14项单元测试、API26和API37各30项仪器用例、API37额外1项图片手势用例及5项原生升级/界面检查通过。新版未在个人手机完整回归。首次打开请阅读回收站规则，可同意或暂不开启；历史内容至少保护30天。

本次未推送GitHub或发布Release。详细行为、迁移说明、Skill映射和限制见源码包docs/v1.1.0/REPORT.md。ZIP备份未加密，卸载前请导出备份。
''', encoding='utf-8')
print(sums, end='')
print(f'{len(files)} source/evidence files packaged; APK {delivered.stat().st_size} bytes')
