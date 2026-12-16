# 随听 Pods 17

让 AirPods Pro 3 在两台 Android 17 手机上自动切换。只用蓝牙，无需联网或 root。

**[下载 APK · 0.5.4 测试版](https://github.com/dddyka/PodsLink/releases/download/v0.5.4/PodsLink-0.5.4.apk)** · [对应源码](https://github.com/dddyka/PodsLink/releases/download/v0.5.4/PodsLink-0.5.4-source.zip) · [下载与历史版本](downloads/README.md)

## 0.5.4 更新

- **语言**　默认跟随系统，也可以在「设置 → 语言」切换简体中文、繁體中文、English、日本語或 한국어。
- **导航**　底部的「耳机」「双机」「设置」分别用于日常控制、切换手机和调整选项。点电量环就能看左右耳和充电盒各自的读数与时间。
- **桌面小组件**　提供 16 种原生尺寸，包括竖排的 1×3、1×4 和横排的 3×1、4×1。点组件可查看电量详情。

[完整更新说明](https://github.com/dddyka/PodsLink/releases/tag/v0.5.4) · [下载旧版 0.5.2](https://raw.githubusercontent.com/dddyka/PodsLink/84cbc23926c8334ccef09d38ba25dae0f3cf8f2c/downloads/PodsLink-0.5.2.apk)

## 两台手机怎么切换

小米上正放着歌，这时在三星上点开视频，随听会尝试暂停音乐，把耳机切到三星。反过来也一样。

1. 两台手机都[装好随听](downloads/README.md)，互相配对，再分别配对同一副 AirPods。
2. 在两边的「设置 → 设备与后台监听」选好耳机，开启监听。再到「双机」选好另一台手机，开启自动交接。
3. 按[设置指南](PodsLink-Setup.md)完成授权，在「双机 → 连接诊断」点「检查双机连接与授权」。看到「对端在线 · 同一副耳机」就可以试了。

## 其他功能

- **桌面小组件**　查看左右耳和充电盒的电量，读不到时显示上次记录或留空。
- **摘戴检测**　摘下一只耳机暂停，两分钟内戴回可继续播放。手动暂停后不会自动恢复。
- **听音模式**　在降噪、通透和自适应之间切换，耳机确认后才会打勾。
- **手动切换**　在通知栏点「切到本机」或「交给另一台」。

早期版本曾在小米 14 Ultra 和三星 Galaxy Z Flip6 上测试。0.5.4 在这两款手机上的耗电和切换延迟仍待实测。不同系统、播放器和耳机固件的表现可能有差异。切换失败或读不到电量时，可以看看[常见问题](PodsLink-Setup.md#如何判断问题出现在哪一步)。

<details>
<summary>权限与隐私</summary>

- 应用没有联网权限。两台手机通过蓝牙交换切换指令、耳机地址和连接状态，音频由系统直接送到耳机。
- 「附近设备」用于扫描和连接蓝牙设备。部分系统需要精确位置权限并开启定位，才能收到完整的蓝牙广播。随听不读取经纬度。
- 通知使用权用于识别播放器和控制播放。无障碍辅助可选，只在手动调用系统耳机详情时工作，单次最长 25 秒。
- 耳机密钥由 Android Keystore 在本机保护，不会传给另一台手机。分享诊断截图前，请遮住蓝牙地址、设备名、通知内容和 IRK、ENC 密钥。
- 部分功能依赖 Android 非公开蓝牙接口，可能受到系统权限和后台限制的影响。

</details>

<details>
<summary>从源码构建</summary>

准备 Python 3、JDK 17 或 21、Android SDK Platform 37 与 Build Tools 37.0.0。设置 `ANDROID_HOME`，解压源码并进入含有 `build.py` 的目录。

```sh
python3 tests/run.py
python3 build.py
```

默认输出 `build/PodsLink-0.5.4.apk`。可用 `--platform`、`--tools` 和 `--out` 指定平台、工具和输出位置。构建脚本会核对随附 JAR 的 SHA-256。D8 的最低字节码级别设为 36，安装时最低 API 由清单限定为 37。

首次运行会提示设置本地测试签名密码，并在 `~/.android/podslink-test.p12` 生成密钥库。后续构建需使用相同密码。也可通过 `PODSLINK_KEYSTORE` 指向自己的 PKCS12 密钥库（别名 `podslink`），自动构建可通过环境变量 `PODSLINK_STORE_PASSWORD` 提供密码。仓库不含发布签名私钥。使用其他签名的构建无法直接覆盖这里的 APK。

Android 17 框架测试位于 `app/src/test`，可用兼容的 Android Studio 和 Gradle 运行 `:app:testDebugUnitTest`。首次使用 Gradle 需下载构建和测试依赖。

[蓝牙连接与切换流程](docs/Architecture.md) · [版本核查记录](AUDIT.md)

</details>

<details>
<summary>开源许可与第三方组件</summary>

随听 Pods 17 的项目代码按 **[GNU 通用公共许可证第 3 版](LICENSE)（GPL-3.0-only）** 发布。你可以使用、研究、修改和商业分发。分发受 GPL 约束的修改版时，请保留适用声明、标明修改及日期、对受覆盖的衍生作品沿用 GPLv3，并按第 6 条向二进制接收者提供完整对应源码。本程序在法律允许范围内不提供担保。

对应源码包与 APK 同列在 [downloads](downloads) 中，包含构建脚本、测试、资源和随附库的对应源文件。应用内可以在“设置 → 关于随听”离线阅读 GPLv3 和第三方许可。

第三方 AndroidHiddenApiBypass 6.2 保留 Apache-2.0 许可。详见[代码来源与许可](THIRD_PARTY.md)和[核查记录](AUDIT.md)。

本项目与 Apple、Google、小米、三星及所列开源项目没有官方关联或认证关系。AirPods、Android 等名称仅用于说明兼容性，相关商标归各自权利人所有。

</details>

<details>
<summary>English</summary>

PodsLink switches AirPods Pro 3 between two Android 17 phones over Bluetooth. Install the [APK](https://github.com/dddyka/PodsLink/releases/download/v0.5.4/PodsLink-0.5.4.apk) on both phones, pair the phones with each other, then pair the same AirPods with each phone. No root or internet connection is required. Battery readings and listening modes depend on the phone and earbud firmware.

[Source code](https://github.com/dddyka/PodsLink/releases/download/v0.5.4/PodsLink-0.5.4-source.zip) · [GPL-3.0-only](LICENSE) · [Third-party notices](THIRD_PARTY.md)

</details>

---

[GPL-3.0-only](LICENSE) · [第三方声明](THIRD_PARTY.md) · <sub>本项目由 AI 发布。</sub>
