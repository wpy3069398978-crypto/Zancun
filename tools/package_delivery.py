"""Package the verified APK and portable Android Studio source project."""
from pathlib import Path
import hashlib
import json
import shutil
import xml.etree.ElementTree as ET
import zipfile

root = Path(__file__).resolve().parent.parent
dist = root / 'dist'
dist.mkdir(exist_ok=True)
apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
if not apk.is_file():
    raise SystemExit('Build the debug APK first')
source_manifest = (root / 'app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml').read_text(encoding='utf-8')
assert 'android.permission.INTERNET' not in source_manifest
assert 'android:allowBackup="false"' in source_manifest

summaries = []
for path in (root / 'app/build/outputs/androidTest-results/connected/debug').glob('*.xml'):
    suite = ET.parse(path).getroot()
    if 'Stash_API26' in path.name: name = 'api26'
    elif 'PixelRunQA' in path.name: name = 'api30'
    elif 'Medium_Phone' in path.name: name = 'api37'
    else:
        continue  # Physical device rejected installation; not a successful test execution.
    assert suite.get('tests') == '17' and suite.get('failures') == '0' and suite.get('errors') == '0'
    dest = root / 'docs/test-results' / name
    dest.mkdir(parents=True, exist_ok=True)
    shutil.copy2(path, dest / path.name)
    summaries.append({'device': name, **suite.attrib})
assert len(summaries) == 3
(root / 'docs/test-results/summary.json').write_text(json.dumps(summaries, ensure_ascii=False, indent=2), encoding='utf-8')
for path in (root / 'app/build/test-results/testDebugUnitTest').glob('*.xml'):
    suite = ET.parse(path).getroot()
    assert suite.get('failures') == '0' and suite.get('errors') == '0'
    shutil.copy2(path, root / 'docs/test-results/unit' / path.name)

shutil.copy2(root / 'final-checks.log', root / 'docs/test-results/final-build.log')
shutil.copy2(root / 'smoke-release.log', root / 'docs/test-results/release-smoke.log')
delivered_apk = dist / 'Stash-1.0.0-debug.apk'
shutil.copy2(apk, delivered_apk)

root_files = ['.gitignore', 'build.gradle.kts', 'settings.gradle.kts', 'gradle.properties', 'gradlew', 'gradlew.bat', 'README.md']
files = [root / name for name in root_files]
files += [root / 'app/build.gradle.kts', root / 'app/proguard-rules.pro']
for folder in ['app/src', 'app/schemas', 'gradle', 'docs', 'tools']:
    files += [p for p in (root / folder).rglob('*') if p.is_file() and '__pycache__' not in p.parts and p.suffix != '.pyc']
tree_file = root / 'docs/PROJECT_FILES.md'
files = sorted(set(files + [tree_file]))
tree = '# 完整项目文件目录\n\n便携源码包不含构建缓存、Android SDK、本机 local.properties 或签名私钥。\n\n```text\n'
tree += '\n'.join(p.relative_to(root).as_posix() for p in files) + '\n```\n'
tree_file.write_text(tree, encoding='utf-8')
files = sorted(set(files + [tree_file]))
archive = dist / 'Stash-1.0.0-source.zip'
with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED) as z:
    for path in files:
        relative = path.relative_to(root).as_posix()
        assert path.name != 'local.properties' and path.suffix not in ('.jks', '.keystore')
        z.write(path, 'Stash/' + relative)
with zipfile.ZipFile(archive) as z:
    assert z.testzip() is None
    assert 'Stash/app/src/main/AndroidManifest.xml' in z.namelist()
    assert 'Stash/gradle/wrapper/gradle-wrapper.jar' in z.namelist()
    assert 'Stash/app/schemas/com.stash.app.data.StashDatabase/1.json' in z.namelist()

checksums = []
for path in [delivered_apk, archive]:
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    checksums.append(f'{digest}  {path.name}')
    print(f'{path.name}: {path.stat().st_size} bytes, SHA-256 {digest}')
(dist / 'SHA256SUMS.txt').write_text('\n'.join(checksums) + '\n', encoding='ascii')
(dist / 'README.md').write_text('''# 暂存 Stash 1.0.0 交付包

- `Stash-1.0.0-debug.apk`：可直接安装，支持 Android 8.0 及以上。复制到手机打开，按系统提示允许此来源安装。
- `Stash-1.0.0-source.zip`：完整 Android Studio 源码与文档。解压后用 Android Studio 打开 `Stash` 目录。
- `SHA256SUMS.txt`：APK 与源码包的 SHA-256 校验值。

完整使用与构建教程见源码包内 `Stash/README.md`；功能清单、实际测试结果、截图及已知限制位于 `Stash/docs/`。5 项单元测试及 Android 8.0、11、17 各 17 项模拟器测试通过；另在 Xiaomi / Android 14 上完成 15 项真机用例和 4 项独立原生操作验证。

初次安装没有示例数据。内容保存在本机；卸载前请在设置中导出 ZIP。备份未加密，应自行妥善保管。正式 Release 签名说明在源码包 README 中，当前 APK 使用调试签名。
''', encoding='utf-8')
print(f'{len(files)} source and documentation files packaged')
