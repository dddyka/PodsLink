# 随听 Pods 17 · PodsLink

**由 AI（ChatGPT / Codex）根据用户需求制作的离线蓝牙耳机助手。** 面向 Android 17（API 37），主要适配目标是小米 14 Ultra、三星 Galaxy Z Flip6 与同一副 AirPods Pro 3。项目包含有独立许可的第三方库。

## 下载与安装

**[直接下载 APK · 0.5.2 测试版](https://raw.githubusercontent.com/dddyka/PodsLink/84cbc23926c8334ccef09d38ba25dae0f3cf8f2c/downloads/PodsLink-0.5.2.apk)** · [备用下载 ZIP（含 APK）](https://codeload.github.com/dddyka/PodsLink/zip/84cbc23926c8334ccef09d38ba25dae0f3cf8f2c) · [对应源码](https://raw.githubusercontent.com/dddyka/PodsLink/84cbc23926c8334ccef09d38ba25dae0f3cf8f2c/downloads/PodsLink-0.5.2-source.zip)

手机上请点上面的「直接下载 APK」。如果看到以 `PK` 开头的乱码，请用系统浏览器打开链接，或下载备用 ZIP，解压后打开 `downloads/PodsLink-0.5.2.apk`。

[安装与双机设置](PodsLink-Setup.md) · [系统架构](docs/Architecture.md) · [开源许可](LICENSE) · [第三方声明](THIRD_PARTY.md)

## 真机测试

| 手机 | 系统 | 用户实测结果 |
| --- | --- | --- |
| 小米 14 Ultra | Android 17 | 通过 |
| 三星 Galaxy Z Flip6 | Android 17 | 通过 |

以上结果由使用这两台手机的项目发起人反馈，未注明具体安装包版本或逐项测试结果。不同系统构建和耳机固件可能影响电量、模式控制及双机切换。

**0.5.2 测试版** 已通过 99 项逻辑检查和 23 项 Android 17 模拟框架测试。此版增加 GPLv3 许可页与对应源码包，蓝牙控制逻辑与 0.5.1 一致。

## 可以尝试的功能

| 功能 | 工作方式和限制 |
| --- | --- |
| 双机切换 | B 开始播放时，A 尝试暂停并释放耳机，B 接入后回报结果。反向同理。需要两台手机互相配对并授权，系统也可能拒绝接管。 |
| 电量与小组件 | 分别显示左耳、右耳和充电盒的电量、来源与时间。缺失时显示上次读数或空值。普通广播为估值。 |
| 降噪、通透、自适应 | 尝试直接连接耳机，收到模式回报后才显示勾选。若系统未开放通道，可尝试系统耳机详情或耳机柄。无需其他耳机控制应用。 |
| 摘戴与媒体 | 尝试摘耳暂停、戴回继续。仅恢复本应用因摘耳而暂停的播放。效果取决于佩戴信息和播放器支持。 |

## 双机设置

1. 检查手机系统。最低、目标和编译 SDK 均为 37。Android 16 和更早版本无法安装。本项目没有验证更高版本。
2. 在两部手机上安装同一份 [PodsLink-0.5.2.apk](https://raw.githubusercontent.com/dddyka/PodsLink/84cbc23926c8334ccef09d38ba25dae0f3cf8f2c/downloads/PodsLink-0.5.2.apk)。可用 [SHA256SUMS](downloads/SHA256SUMS) 核对文件。该包使用测试签名，能覆盖同签名的 0.5.0、0.5.1。
3. 在系统蓝牙里将两部手机互相配对，再分别配对同一副耳机。打开随听，选择耳机与对端手机，按[双机测试指南](PodsLink-Setup.md)授权并运行“双机自检”。

## 权限与隐私

- 无需 root。安装包未声明互联网、网络状态或 Wi-Fi 权限。两台手机通过蓝牙交换交接指令、耳机地址和状态。音频由系统路由。
- “附近设备”用于蓝牙扫描与连接。完整扫描可能还需要精确位置权限和系统定位开关。应用不查询经纬度。
- 通知使用权用于读取媒体会话、控制播放。可选的无障碍服务仅用于用户主动发起的系统耳机详情操作，操作窗口最长 25 秒。开启前请阅读系统授权提示。
- 耳机密钥在本机由 Android Keystore 保护，不会通过双机协议传输。提交问题时请遮挡蓝牙地址、设备名称、通知内容和 IRK、ENC 密钥。
- 部分功能尝试调用 Android 非公开蓝牙接口。系统权限、厂商蓝牙栈、后台限制及耳机固件都会影响结果。

## 构建与测试

准备 Python 3、JDK 17 或 21、Android SDK Platform 37 与 Build Tools 37.0.0。设置 `ANDROID_HOME`，解压源码并进入含有 `build.py` 的目录。

```sh
python3 tests/run.py
python3 build.py
```

默认输出 `build/PodsLink-0.5.2.apk`。可用 `--platform`、`--tools` 和 `--out` 指定平台、工具和输出位置。构建脚本会核对随附 JAR 的 SHA-256。D8 的最低字节码级别设为 36，安装时最低 API 由清单限定为 37。

首次运行会提示设置本地测试签名密码，并在 `~/.android/podslink-test.p12` 生成密钥库。后续构建需使用相同密码。也可通过 `PODSLINK_KEYSTORE` 指向自己的 PKCS12 密钥库（别名 `podslink`），自动构建可通过环境变量 `PODSLINK_STORE_PASSWORD` 提供密码。仓库不含发布签名私钥。使用其他签名的构建无法直接覆盖这里的 APK。

Android 17 框架测试位于 `app/src/test`，可用兼容的 Android Studio 和 Gradle 运行 `:app:testDebugUnitTest`。首次使用 Gradle 需下载构建和测试依赖。

## 发布与许可

随听 Pods 17 的项目代码按 **[GNU 通用公共许可证第 3 版](LICENSE)（GPL-3.0-only）** 发布。你可以使用、研究、修改和商业分发。分发受 GPL 约束的修改版时，请保留适用声明、标明修改及日期、对受覆盖的衍生作品沿用 GPLv3，并按第 6 条向二进制接收者提供完整对应源码。本程序在法律允许范围内不提供担保。

对应源码包与 APK 同列在 [downloads](downloads) 中，包含构建脚本、测试、资源和随附库的对应源文件。应用内可以在“设置 → 关于随听 Pods 17”离线阅读 GPLv3 和第三方许可。

第三方 AndroidHiddenApiBypass 6.2 保留 Apache-2.0 许可。详见[代码来源与许可](THIRD_PARTY.md)和[核查记录](AUDIT.md)。

本项目与 Apple、Google、小米、三星及所列开源项目没有官方关联或认证关系。AirPods、Android 等名称仅用于说明兼容性，相关商标归各自权利人所有。

**English** · PodsLink is an independent, AI-built offline Bluetooth companion targeting Android 17 (API 37) and AirPods Pro 3. It includes a separately licensed library. The project initiator reports successful real-device tests on Xiaomi 14 Ultra and Samsung Galaxy Z Flip6, both running Android 17. The exact build and individual feature results were not specified. Project code is licensed under GPL-3.0-only, without warranty to the extent permitted by law. The APK and its corresponding source are provided together. AndroidHiddenApiBypass 6.2 remains under Apache-2.0.
