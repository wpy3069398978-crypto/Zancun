# 暂存 Stash · Android 1.0.0

暂时保存，及时清理。原生 Android 临时信息收纳箱，无账号、无广告、无统计、无服务器。应用不申请 INTERNET 权限，核心功能可完全离线使用。

## 安装与运行

[**下载 Android 安装包（APK）**](https://github.com/wpy3069398978-crypto/Zancun/releases/download/v1.0.0/Stash-1.0.0-debug.apk) · [发行版与版本说明](https://github.com/wpy3069398978-crypto/Zancun/releases/tag/v1.0.0)

支持 Android 8.0 及以上，当前提供 Debug 签名测试包。手机打开下载的 APK，按系统提示允许此文件来源安装应用即可，无需自行编译。首次打开没有示例数据。卸载应用会删除本地内容，请先导出备份。本机交付副本位于 `dist/Stash-1.0.0-debug.apk`。

Git 仓库包含源码、文档和测试证据；`dist/` 是本机交付目录，不纳入版本控制。克隆项目后可按下方命令自行构建 APK。

在 Android Studio 中打开本项目根目录，等待 Gradle 同步完成，选择手机或模拟器，点击 Run。开发阶段下载依赖需要电脑联网，手机运行不需要网络。

本机已有 Android Studio 自带 JDK，PowerShell 可执行：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug
```

Android SDK 路径由本机 `local.properties` 提供，不应提交到公开仓库。工程编译/目标 SDK 为 37，最低 API 26，使用项目自带 Gradle Wrapper。修改 SDK 或工具链后先验证依赖兼容性。

## 使用方法

- 首页加号：保存文字、网页链接或图片，默认有效期 7 天，可选永久或指定日期。留空标题自动生成。
- 在浏览器、相册等应用的系统分享菜单选择“暂存”：自动填入内容，保存后返回来源应用。一个网页链接识别为链接，多链接作为文字；图片附带的文字保留为说明。
- 点击信息查看详情，可复制、放大文字、分享、编辑、打开网页、缩放图片或延期。
- 更多菜单处理单条信息；左滑显示快捷操作；长按进入多选，可批量整理。
- 到期只改变展示状态，不自动删除。归档会停止提醒；回收站不自动清空。永久删除及清空需要确认。
- 编辑内容自动保留为本地草稿，首页“未完成草稿”可继续。新分享不会覆盖旧草稿。明确放弃才移除草稿；相对期限从正式保存起算。
- 提醒默认关闭。设置中的“新建时默认提醒”不改变已有记录。通知被系统禁用时仍可保存，界面提供系统设置入口；系统省电可能导致延迟，无法保证精确到秒。
- 通知默认隐藏标题和正文，可选择显示标题；正文始终隐藏。

## 图片与备份

图片复制到应用私有存储，保留收到的原文件。每条最多 20 张，单张最多 25MB，合计最多 100MB；格式必须能被当前 Android 系统解码。部分图片失败时明确反馈，用户确认后才可保存成功部分。

设置中通过系统文件选择器导出/导入 ZIP。备份包含暂存、归档、回收站、草稿、图片与偏好设置。**ZIP 未加密，持有文件的人可以读取内容**。若自行选择云盘提供的文件位置，文件传输由该系统文件提供方处理。

导入先检查格式版本、状态、附件路径、大小及 SHA-256。只合并，不清空或覆盖原内容：相同内容跳过，标识冲突时另存。重复导入不会不断增加相同内容。偏好设置只有勾选后才恢复；过去的提醒不补发。安全限制：解压总量最多 1GB、清单最多 32MB、文件最多 100,000 个。

系统自动云备份和设备转移备份已关闭，请自行保存 ZIP。缓存清理保留正式内容和草稿引用的图片。永久删除会清除数据库记录并清理不再被其他内容/草稿引用的附件，不提供专业安全擦除保证。

## 工程结构

```text
app/src/main/java/com/stash/app/
  MainActivity.kt          桌面与系统分享入口
  StashApplication.kt      应用级 Repository
  StashViewModel.kt        页面状态与串行操作
  Reminders.kt             WorkManager、通知及系统时间变化
  data/                   Room、草稿、DataStore、文件与备份
  ui/                     Compose 页面、导航、主题与交互
app/schemas/              Room 数据库版本快照
app/src/test/             时间与链接规则测试
app/src/androidTest/      真实数据库、备份、界面和提醒测试
docs/                     验收记录、截图及开发决策
tools/                    本机构建/测试辅助脚本
dist/                     最终交付文件
```

Room 当前版本为 1。未启用破坏性迁移。后续改变表结构必须增加版本、编写保留数据的 Migration，并通过迁移测试，不能以删除数据库解决升级问题。

## 测试

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
# 启动模拟器或连接手机后：
$env:ANDROID_SERIAL = 'emulator-5554'
.\gradlew.bat :app:connectedDebugAndroidTest
```

实际执行结果与未验证项目见 [测试报告](docs/TEST_REPORT.md)。测试会在测试设备的本应用沙盒创建并清理测试内容，应使用专用模拟器，避免在已有个人数据的安装上直接运行仪器测试。

已完成 Xiaomi 22101316C / Android 14 的 [真机测试](docs/PHONE_TEST_REPORT.md)。个人手机应只显式选择安全套件：`RepositoryTest` 与 `PhysicalDeviceTest`，后者还需传入 `-e physicalDevice true`，否则默认跳过。不要在个人手机上运行会清空数据库的 `AppWorkflowTest`。

```powershell
# 先构建并安装测试辅助 APK，再使用手机的实际设备序列号：
.\gradlew.bat :app:assembleDebugAndroidTest
adb -s PHONE_SERIAL install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s PHONE_SERIAL shell am instrument -w -r -e physicalDevice true -e class 'com.stash.app.RepositoryTest,com.stash.app.PhysicalDeviceTest' com.stash.app.test/androidx.test.runner.AndroidJUnitRunner
```

## Release 构建与签名

`./gradlew :app:assembleRelease` 生成经 R8 优化的未签名 Release APK，不能将未签名文件当作可安装交付包。当前可直接安装的是 Debug APK。

正式签名推荐 Android Studio：Build → Generate Signed App Bundle / APK → APK → 新建或选择自己的密钥库 → 选择 release → 完成。密钥库放在项目之外，备份到可信位置。签名密码、私钥、密钥库不要提交到公开仓库；丢失签名密钥将影响后续覆盖升级。

Debug 与正式 Release 签名不同，通常不能直接互相覆盖安装。切换前先导出 ZIP，再卸载旧版本、安装新版本并恢复备份。
