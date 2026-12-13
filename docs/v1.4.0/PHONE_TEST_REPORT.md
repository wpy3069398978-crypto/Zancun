# 暂存 Stash V1.4.0 P0 验收记录

日期：2026-12-13。版本 1.4.0，versionCode 5。验收范围为 P0。

| 子项 | 涉及文件 | 验证结果 |
| --- | --- | --- |
| P0-1 结构化提取 | `SmartExtract.kt`、`SmartExtractTest.kt` | 19 个提取测试通过，覆盖丰巢和菜鸟格式、日期和手机号误判、重复值及五项上限。离线 OCR 对合成短信和日期图的提取结果也已验证。 |
| P0-2 数据升级与备份 | `Database.kt`、`StashApplication.kt`、`StashRepository.kt`、`BackupManager.kt`、`app/schemas/` | Room 1→2 插桩测试通过，保留两条旧记录、附件引用与草稿。旧 ZIP v1 导入、新 ZIP 往返、重复导入保留本地审核结果均通过。同签名 Release 覆盖模拟器中的 1.3.0，旧条目仍可读，打开详情才产生提取字段。 |
| P0-3 详情页 | `DetailScreen.kt`、`KeyInformation.kt`、双语资源 | 关键信息及独立复制按钮通过插桩验证，剪贴板中的改后取件码逐字比对。原文可折叠，详情可查看字段出处。 |
| P0-4 首页 | `HomeScreen.kt`、`KeyInformation.kt`、双语资源 | 首页复制通过插桩验证，剪贴板值准确，页面停留在首页。 |
| P0-5 OCR 确认保存 | `OcrDialog.kt`、`OcrEngine.kt`、`StashViewModel.kt`、`app/proguard-rules.pro` | 字段编辑、左滑移除、取消零新增、保存与标题生成通过验证。API 26 上，R8 Release 通过系统选择器读取合成快递图片，在无默认网络且 Google Play 服务停用时识别并保存。 |

## 测试范围

- `testDebugUnitTest` 通过，共 35 项。API 26 模拟器的迁移、仓库和功能套件共 22 项通过。最终界面改动额外复验两项，其中一项是新增的左滑移除测试。Release 构建通过，APK 未声明 INTERNET 权限。
- 首轮 Release 发现 ML Kit 的反射初始化构造函数被 R8 移除。加入针对组件注册器的保留规则后，修复版在离线模拟器上完成识别和保存，分别从首页与详情复制并粘贴得到 `A8-6031`，无前缀、冒号或空白。
- 验收图片为可复现的合成素材。使用真实快递截图和实体手机完成 Release 离线流程、复制粘贴、旧备份恢复，仍是待验收项。本轮未在个人手机上安装、导入或修改数据。
- APK 使用与既有安装包相同的本机调试证书签署，便于覆盖测试。构建变体为经过 R8 的 Release。
- APK SHA-256：`7a992ded5ff259d407c3d8e3b2369fe6d7b16fdd6aa10ea0d67c474bdc709f9c`。
