# 0.7.1 构建与验证记录

2026 年 12 月 24 日。Android 17 框架模拟环境中的测试结果。没有连接小米 14 Ultra、Galaxy Z Flip6 或 AirPods Pro 3。未验证厂商桌面是否接受请求或具体系统版本的权限名称。

## 安装包

| 项目 | 结果 |
| --- | --- |
| 版本 | 0.7.0（13）→ 0.7.1（14） |
| 应用 ID | cn.arycat.pods.android17.dual |
| 平台 | 最低、目标、编译 API 均为 37 |
| 体积 | 462,725 字节 |
| SHA-256 | e602f1d5b0260f36dfb321e0b7e32c4d9f87251abb1e6fa7f308b7643e882d7f |
| 证书 SHA-256 | 568ecd5708bec76d95bedf362cbfb97da262ab781e29c1de42abd657f5bf6328 |
| 签名和兼容性 | v3 验证、ZIP 完整性和 16 KB 页面对齐检查通过。包名、证书和 16 个组件提供者与 0.7.0 相同 |
| 权限 | 仅新增 com.android.launcher.permission.INSTALL_SHORTCUT。未增加网络、壁纸读取、悬浮窗或特权绑定权限 |
| 工具 | JDK 21、Java 17 目标、Android SDK Platform 37、Build Tools 37.0.0、JUnit 4.13.2、Robolectric 4.18.1 |

## 自动化验证

| 套件 | 通过项 | 检查内容 |
| --- | ---: | --- |
| LogicTests | 255 | 逻辑断言，覆盖交接、通话保护、协议、电量、佩戴与多语言 |
| ScreenTest | 50 | 连接、媒体、通知、权限、语言、导航和服务 |
| AppearanceTest | 8 | 颜色存储、独立组件、壁纸开关、预览与尺寸 |
| ReleaseTest | 18 | 16 款原生组件的固定请求、重复点击、拒绝及超时，另含连接、通知和电量 |
| CloudTest | 8 | 明暗切换、主题同步、昼间配色还原、挖孔安全区、无弹窗、迟到放置、拒绝回执和手动重试 |
| RenderTest | 1 | Android 原生 View 和 RemoteViews 绘制，实际比较局部重绘与整页重绘的标题像素 |

界面测试在 320、360、412 dp 等宽度下测量控件。标题测试故意保留上一页像素，只重绘顶部区域，在壁纸透出开关两种状态下依次切到双机、设置、设备与后台监听、切换偏好和耳机，对照全新画布的同一区域。模拟小米桌面只接收请求、既无弹窗也不回执，验证不会误报成功或自动重复提交。模拟已放置但没有回执时，按新增组件编号确认。模拟组件和耳机电量不写入发行包。

## 限制与复测

测试使用本地 SDK、AAPT2、D8 和 JUnitCore，未将真机安装或厂商行为算作通过。编译器提示 Java 17 模块路径及部分既有 API 弃用，Robolectric 输出过 Invalid ID 0x00000000 日志，测试无断言失败。系统桌面仍可拒绝放置，权限设置只有用户可更改。真实设备的显示、系统字体、桌面位置、后台蓝牙和耗电请按 [真机清单](DeviceChecks.md) 核对。

[逐项逻辑检查](qa/logic.txt) · [JUnit 用例清单](qa/junit.txt) · [APK 核验](qa/apk-verification.txt)。构建与测试办法见 [README](../README.md)。私钥、口令、截图和工具链未包含在源码包中。
