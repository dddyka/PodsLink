# 代码来源与许可

## 项目许可

本项目由 AI 根据用户需求编写，项目自身的代码、界面资源、构建脚本和测试按 [GPL-3.0-only](LICENSE) 发布，仅适用第 3 版。收件人可依此使用、修改及再分发。组合程序按 GPLv3 分发，第三方库的原许可及版权声明保留。参见 [Apache 软件基金会的兼容性说明](https://www.apache.org/licenses/GPL-compatibility.html)。

## 安装包中的第三方代码

[AndroidHiddenApiBypass 6.2](https://github.com/LSPosed/AndroidHiddenApiBypass/tree/v6.2) 由 LSPosed 提供，署名为 **Copyright (C) 2021-2025 LSPosed**。它采用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)，用于尝试访问部分系统蓝牙接口。系统仍会执行蓝牙权限检查。

- Maven 坐标为 `org.lsposed.hiddenapibypass:hiddenapibypass:6.2`。可查阅[发布元数据](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.module)、[许可声明](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.pom)和[上游源码包](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2-sources.jar)。
- 仓库中的 `app/libs/hiddenapibypass-6.2.jar` 为原版 AAR 内的 `classes.jar`，仅重命名。构建 APK 时由 D8 编译。没有修改该库的源码。上游 AAR 内未发现另附的 NOTICE。
- [署名及 Apache 2.0 英文全文](app/src/main/assets/THIRD_PARTY_NOTICES.txt)随源码和 APK 分发，APK 中的路径为 `assets/THIRD_PARTY_NOTICES.txt`。再次分发时请遵守该许可第 4 条等适用条款。
- 随仓库提供 [6.2 对应源码与构建文件](third_party/AndroidHiddenApiBypass-6.2-source.zip)。来源为 [v6.2 提交 4efc64f](https://github.com/LSPosed/AndroidHiddenApiBypass/tree/4efc64fcada7df15e7b5ba068e774343b760270d) 中的 library 和 stub 主源文件、清单、Gradle 脚本、配置及原版 LICENSE。generated 目录另收录 Maven 源码包的 BuildConfig.java，供核对。四个主 Java 源文件与 Maven 源码包逐字节相同。上游的 CI、测试、包装器及其他无关文件未打包。
- 主程序构建直接使用通过哈希校验的发布 JAR。若要重建库，可解压该库的源码包，在含 settings.gradle.kts 的目录中使用上游所指定的 Gradle 9.8.0 和 Android SDK 37 构建 `:library:assembleRelease`。Gradle 会自动生成 BuildConfig。若需上游 Git 标签环境，可检出上述固定提交。自编译 JAR 的字节可能不同，替换时需要相应调整本地构建脚本中的哈希。

## 构建、测试与资料

构建脚本调用本机的 Android SDK、JDK 与 Python。Gradle 测试配置引用 [JUnit 4.13.2](https://github.com/junit-team/junit4/blob/r4.13.2/LICENSE-junit.txt) 和 [Robolectric 4.18.1](https://github.com/robolectric/robolectric/blob/master/LICENSE)。工具及测试框架本体未随本仓库或此 APK 分发。

开发过程中查阅过 Android 文档、CAPod 和 LibrePods 中的蓝牙通信实现、设备样本及兼容性讨论，以及 stuffz/airpods 中的广播布局研究。在充电盒标记、厂商广播格式、模式命令等位置，相同硬件要求相同协议常量。随听的程序使用 Java 实现。来源与抽查范围见[核查记录](AUDIT.md)。列出参考资料不代表这些项目参与开发或提供背书。

所有设备和品牌名称仅用于描述目标环境。图标是由矢量路径绘制的波形。本项目未附带设备厂商的照片、标志或专有字体。

## 0.7.0 修改说明 · 2026 年 12 月 24 日

本次修改交接状态、电量与佩戴、模式确认、扫描时机、界面、桌面添加和测试。三款参考应用仅作本地静态研究，未获得可再分发其实现的许可，未包含其 APK、反编译清单、代码、图标、音效、厂商指令表或 SDK。交互及状态处理用本项目原有结构独立实现。分析范围、版本和取舍见[技术比较](docs/Comparison.md)。原有库、对应源文件与许可声明均保留。
