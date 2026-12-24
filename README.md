[简体中文](README.md) · [繁體中文](README.zh-Hant.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)

# 随听双机 · 0.7.1 Beta

用蓝牙在两台 Android 17 手机上切换 AirPods Pro 3。无需 root，应用没有联网权限。

**[下载 APK · 0.7.1](https://github.com/dddyka/PodsLink/releases/download/v0.7.1/PodsLink-0.7.1.apk)** · [源码](https://github.com/dddyka/PodsLink/releases/download/v0.7.1/PodsLink-0.7.1-source.zip) · [历史版本](downloads/README.md#history) · [SHA-256](downloads/SHA256SUMS)

## 0.7.1 更新

修正切页时标题重叠的问题，新增云端浅蓝和星夜蓝配色。点右上角可切换浅色、深色或跟随系统。

小米桌面没有弹窗时，先检查桌面。若组件还没出现，可在「设置 → 桌面小组件」打开桌面权限设置后重试，也可以从桌面手动添加。

## 从 0.5.4 升级

状态栏可显示两只耳机中较低的有效电量。双机自检结束后会重新同步忙闲状态，避免短暂的忙碌标记一直阻止切换。

建议两台手机都覆盖更新。若提示签名冲突，请保留原应用并核对安装包来源。

255 项逻辑检查通过。尚未在小米 14 Ultra 和 Galaxy Z Flip6 上验证本版的切换延迟、续航及桌面授权。

## 双机设置

两台手机先互相配对，再分别配对同一副耳机。在两边选择耳机并开启后台监听，然后在「双机」中选中另一台手机，打开自动切换。

[使用指南](PodsLink-Setup.md) · [更新日志](CHANGELOG.md) · [蓝牙架构](docs/Architecture.md) · [测试记录](docs/Validation.md)

[Release notes](https://github.com/dddyka/PodsLink/releases/tag/v0.7.1) · [GPL-3.0-only](LICENSE) · [Third-party notices](THIRD_PARTY.md) · AI-assisted development
