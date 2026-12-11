# V1.2.0 Liquid Glass 实现与验收

日期：2026-12-11（Asia/Shanghai）。本版在 V1.1.0 上重绘视觉和交互，保留原数据与业务。本次未安装到个人手机、未执行真机测试、未推送 GitHub、未创建或覆盖 Release。

## 实际界面

| 场景 | V1.1 | V1.2 液态玻璃 |
|---|---|---|
| 首页 | [旧版](screenshots/before-home-light.png) | [日光](screenshots/after-home-light.png) / [暗夜](screenshots/after-home-dark.png) |
| 详情 | [旧版](screenshots/before-detail-light.png) | [新版](screenshots/after-detail-light.png) / [玻璃菜单](screenshots/after-detail-menu.png) |
| 设置 | [旧版](screenshots/before-settings-light.png) | [新版](screenshots/after-settings-light.png) |

其他实际截图：[浅色存储](screenshots/after-storage-light.png)、[暗夜存储](screenshots/after-storage-dark.png)、[浅色日历](screenshots/after-calendar-light.png)、[暗夜日历](screenshots/after-calendar-dark.png)、[搜索键盘](screenshots/after-search-keyboard.png)、[编辑键盘](screenshots/after-editor-keyboard.png)、[草稿](screenshots/after-drafts.png)、[回收站保护](screenshots/after-trash-protected.png)、[1.5倍字号首页](screenshots/after-home-large-font.png)、[大字号期限](screenshots/after-expiry-large-font.png)、[大字号编辑](screenshots/after-editor-large-font.png)、[API26降级材质](screenshots/after-home-api26-fallback.png)。界面数字为该测试安装的真实数据和文件统计，内容是受控夹具。

动态证据：[实际冷启动录屏](video/prism-cold-start.mp4)、[切页与归档录屏](video/liquid-controls.mp4)、[共享底板逐帧图](motion-frames/)。录屏用于查看外观和动作，不作为真机帧率承诺。

## 玻璃渲染实现

继续使用 Kotlin / Jetpack Compose。Material3仅承担部分布局、文字及图标基础；原有可见按钮、选项、切换、复选、单选、输入框、菜单、提示条和日期时间选择器已重绘。系统键盘、文件选择器、通知和文字选择工具条由Android提供。

`GlassScene.kt` 建立无循环依赖的两个绘制树：

1. **柔光场**：日光/暗夜四个低饱和光源，由Canvas绘制并记录到ambient GraphicsLayer。
2. **正文层**：记录柔光场与页面内容。内容卡片采样ambient，避免把卡片自身再次采样。
3. **悬浮层**：导航、加号和反馈通过portal在正文捕获之外绘制，弹窗使用独立窗口；它们采样body。背景滤镜完成后再绘制文字，保持前景锐利。
4. **材质**：约1.3物理像素顶左亮棱、低频彩色焦散、清透中性色、同心圆角。阅读弹层使用更强的中性色底以维持可读性；不把每个正文卡片都变成实时折射层。

| 系统 | 行为 |
|---|---|
| API26–30 | 保留四极场、采样柔光、亮棱、焦散和交互动效；不声称具备同等实时背景模糊/折射 |
| API31–32 | 对正文背景使用RenderEffect模糊 |
| API33及以上 | 模糊后使用AGSL进行轻量边缘折射和色散，采样坐标钳制在输入范围内 |

这不是仅给透明面板调用`Modifier.blur()`：该API处理自身内容；本版显式提供已捕获的背景输入。平台依据：[GraphicsLayer记录绘制](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers)、[RenderEffect](https://developer.android.com/reference/android/graphics/RenderEffect)、[AGSL系统支持](https://developer.android.com/develop/ui/views/graphics/agsl)。未升级到未固定的新Compose backdrop开发接口；本版沿用BOM 2026.02.01对应的Compose 1.10.4。

## 动效与字体

- 导航水滴沿目标方向拉伸，纵向按`1/sqrt(scaleX)`收缩，弹簧回弹；短距离保留细液桥，超过阈值断开。图标和文字在透镜中心轻微放大。
- 卡片和详情共享**同一玻璃底板**，通过sharedElement连续变换边界，配置200ms。文字留在独立页面：旧字60ms退场，新字延迟100ms后用100ms进入。通知等没有起始卡片的入口采用普通过渡。
- 归档、删除和保存完成后，从实际操作位置飞向对应导航或计数位置，包含短尾迹和落点光圈；飞行动画不阻塞数据库提交或下一次操作。
- 首页计数采用真实值、等宽数字和逐位滚动。选择、长按和保存使用轻触觉反馈。
- 桌面冷启动配置800ms棱镜过渡，恢复前台不重播；系统动画关闭或触摸探索启用时跳过开屏。无关的水杯、呼吸工具、任务完成星花不加入此收纳应用。
- Noto Sans SC可变字体本地内置，覆盖正常、中等、半粗和粗体，支持系统字号。来源：[Google Fonts官方字体](https://github.com/google/fonts/tree/main/ofl/notosanssc)。字体17,772,300字节，SHA-256为`a3041811a78c361b1de50f953c805e0244951c21c5bd412f7232ef0d899af0da`。SIL OFL许可随APK和源码分发，并可在关于页查看。

## 渲染和动作证据

`GlassRenderingTest` 在API37上使用可变条纹背景，分别捕捉未过滤、模糊、背景变化、折射状态，均为真实GPU结果：

| 指标 | 结果 |
|---|---|
| 未过滤背景边缘能量 | 0.062196 |
| 过滤后背景边缘能量 | 0.010766（包含清晰前景文字） |
| 过滤前/后不透明前景文字像素 | 3288 / 3270 |
| 仅改变背景后的变化采样点 | 7846 |
| 开启折射后的边缘变化采样点 | 11757 |

原始值见[render-proof.json](render-proof/render-proof.json)，图像见[未过滤](render-proof/unfiltered.png)、[模糊](render-proof/blurred.png)、[背景变化](render-proof/changed-backdrop.png)、[折射](render-proof/refracted.png)。这些受控图像用于验证渲染，不代表真实用户内容。

`GlassMotionTest` 保存0、32、64、96、128、160、208、240ms画面。240ms检查时详情操作可达；返回原行的上下、左右位置差均为0像素，见[动作检查](motion-frames/transition-check.json)。文本时序按动画帧对齐，逐帧图已人工检查；不把两个不透明底板叠画作为展开效果。

额外图片用例验证删除外部原图后私有副本仍可查看、真实双指缩放、缩小和复位；[适配](screenshots/emulator-image-fit.png)、[缩放](screenshots/emulator-image-zoomed.png)、[复位](screenshots/emulator-image-reset.png)。沿用的测试类名包含PhysicalDeviceTest，但本次实际设备是模拟器。

## 数据与构建

- 包名仍为`com.stash.app`；versionName 1.2.0、versionCode 3；最低API26、compile/target37不变。
- Room schema仍为v1，无表结构或破坏性迁移。V1.1的期限、提醒、草稿、归档、365天清理保护、1GB提醒和ZIP格式继续使用原逻辑。
- 原有偏好、安全授权与保护期不重置。实际V1.1→V1.2覆盖安装前后，三种状态夹具字段完全一致；500天旧回收站条目仍受已有30天保护规则约束。
- 没有新增网络服务、广告、统计SDK或INTERNET权限。字体与着色器都随包离线运行。
- 与V1.1交付APK的Debug证书一致，覆盖升级无需卸载。证书和最终APK摘要见`test-results/summary.json`及`signature.txt`。

## 实际测试

| 检查 | 结果 |
|---|---|
| Debug APK与测试APK构建 | 通过 |
| 单元用例 | 14/14 |
| API26模拟器 | 34/34，含旧系统材质、减少动画、日历与卡片返回 |
| API37模拟器 | 35/35，含真实采样/折射、锐利前景、减少动画、空分享和卡片逐帧 |
| API37图片手势专项 | 1/1 |
| 原生升级/界面检查 | 5/5 |
| Lint | 0错误、47警告 |

原始用例、构建及静态报告见[test-results](test-results/)。Lint警告包含依赖更新建议、既有资源及部分上游自定义lint不兼容导致的检查跳过，不声称检查了全部上游规则。数据与UI全套测试仅对专用模拟器执行；破坏性夹具套件增加模拟器判断及清理前置状态保护，仍不应在个人手机选择整个测试包。

## Skill映射与限制

已读取app-craft-pro主文及四份references，执行只读`setup.mjs --check`；可选ui-ux-pro-max未安装，不影响独立使用。开发前给出六行导演蓝图，grilling的五项取舍均经用户确认后开始实施。

四极场、清透材质、细亮棱、焦散、同心圆角、80/20强调、液态导航、短液桥、共享底板、文字隔离、飞行反馈、等宽数字、开源字体、棱镜开屏、触觉、安全区、键盘和减少动画均映射为实际Android代码。

HTML的viewport、CSS和393×852演示外壳不套到真实Android窗口；不画假灵动岛，不新增无关业务。技能的`audit.mjs`仅识别HTML/CSS，无法评价Compose，所以记录为不适用，不伪造≥92分。使用实际构建、GPU像素证据、截图和操作验收。

本版未装到个人手机，未做真机测试；用户手机的帧率、功耗、厂商驱动表现和预测返回手势没有新验收。API31–32模糊路径未单独做该版本设备的仪器验证；API26降级与API37折射路径已经验证。录屏、模拟器用例和受控图片不替代真机性能结论。

上述记录反映开发验收阶段的状态。后续按用户要求，已在个人手机上使用同签名APK完成保留数据覆盖安装，确认versionName为1.2.0、versionCode为3、首次安装时间不变；没有启动应用或执行真机功能测试。

本次公开发布使用现有仓库的v1.2.0标签，包含源码、APK、源码ZIP及SHA-256校验文件，V1.0历史版本继续保留。发行说明见[RELEASE_NOTES.md](RELEASE_NOTES.md)。
