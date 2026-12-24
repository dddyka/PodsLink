# 随听 Pods 17 · 0.5.2 代码与许可核查

核查日期为 2026 年 12 月 15 日。范围为 0.5.0、0.5.1 与采用 GPL-3.0-only 的 0.5.2 源码及 APK。核查由 AI 辅助完成。

**结论**　发现 1 个随应用分发的第三方运行库 AndroidHiddenApiBypass 6.2。它允许按 Apache 2.0 条件分发。0.5.1 已按上游源码修正署名。0.5.2 的项目代码采用 GPL-3.0-only，已附两套许可和库的对应源码。下列比对未发现需因复制其他项目的业务代码而暂停发布的证据。未取得覆盖所有代码及全部权利的法律鉴定。

## 一、依赖和安装包

核对了 Gradle 依赖、Python 构建脚本、JAR、APK 内的 DEX 类定义、资源和签名。0.5.2 的 242 个类定义中，230 个在应用命名空间，12 个在 LSPosed 命名空间，计数包含编译生成的类。未发现额外 DEX、原生动态库、捆绑的测试框架或其他耳机应用。0.5.0 对应为 228 个应用类和 12 个 LSPosed 类。

| 核查对象 | SHA-256 |
| --- | --- |
| [Maven Central 的原始 AAR](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.aar) | `dcdbd6fc8f70d722b06700cbe30888ded5d329bc3088d3ad92deddbdc8895db3` |
| AAR 内的 classes.jar，与仓库中的 JAR 逐字节一致 | `72ac984da7629f68e396c6fe54956cf71a05aa0834467cd592deeca72b2d6d8f` |
| 0.5.0 APK | `0b4360b6b3d45bdcf791d5a3a60e32b80f7cb780111ef79feb4a389aeded3c0b` |
| 0.5.1 APK | `40b0d209639d53f2602d9d208f659ce9acb1486bc3f327b6ae9df3944401210f` |
| 0.5.2 APK | `e7989fbd956fc0cde2bce9b49df6b88c68b3675c01d847fcb93da93daccc89bc` |
| 三版相同的签名证书 | `e7906806c8ca3d15fd4c23fadfd9134cffebb8f45ee7423acc4d1483e6a108dd` |

0.5.0 附带的 LSPosed 署名结束年份为 2026。上游 6.2 源码包中 Helper.java 和 HiddenApiBypass.java 的结束年份均为 2025。0.5.1 已修正，加入应用内许可页，保留[许可文件](app/src/main/assets/THIRD_PARTY_NOTICES.txt)。0.5.2 增加 GPLv3 许可页，核对了 APK 内两份许可与源码中的文件，均逐字节一致。

## 对应源码

项目源文件、资源、构建和测试脚本与 [LSPosed 对应源码](third_party/AndroidHiddenApiBypass-6.2-source.zip) 随版本一起提供。第三方库的四个主 Java 文件与 Maven Central 的源文件一致，另附上游编译桩、Gradle 脚本和生成的 BuildConfig.java 供核对。已检查 Apache 软件基金会关于 [Apache 2.0 与 GPLv3 的兼容性](https://www.apache.org/licenses/GPL-compatibility.html) 的说明。组合程序的 GPLv3 许可不取代单独组件的 Apache 2.0 许可。

## 二、相似代码抽查

以下为对照组。文件数按各提交中入选的源码和资源文件计算，多个版本会有重复。列入对照不表示项目包含其中的代码。

| 项目与固定提交 | 仓库许可 | 文件数 |
| --- | --- | ---: |
| [CAPod · 5143b06](https://github.com/d4rken-org/capod/tree/5143b0607cedf9af2f50f1ca37558e517affb235) | GPL-3.0 | 1045 |
| [CAPod · 90327f1](https://github.com/d4rken-org/capod/tree/90327f12e716723c3fb30ab440498bccba1ff8a6) | GPL-3.0 | 1004 |
| [LibrePods · 89356c0](https://github.com/librepods-org/librepods/tree/89356c08cea3db0b6b54792d9329d09a87cc85fa) | GPL-3.0 | 229 |
| [stuffz/airpods · 8bd0354](https://github.com/stuffz/airpods/tree/8bd035451668388860e62fcc0a4a624a608d9d3a) | MIT | 17 |
| [juanmmm21/PodDeck · c332fd2](https://github.com/juanmmm21/PodDeck/tree/c332fd2087cb1937bdc90c6147c50a3d7b076da4) | MIT | 40 |
| [AlexAli29/auricle · 5201a9e](https://github.com/AlexAli29/auricle/tree/5201a9e1b2c76251fe5bbd71510f3f3a4fadf26e) | MIT | 63 |

- 以随听自身的 Java、XML、Gradle、Python 文件为样本，单独排除已明确标注来源的第三方库，筛查对照组中不超过 3,000,000 字节的常见源码、脚本及 XML 文件，共 2,398 个文件版本。逐文件 SHA-256 比对未发现完全相同的文件。
- 另比对去空白后长度超过 33 的有效行，以及过滤注释和导入后含至少 4 个较长单词的连续 20 个词法单元。重复项为 Android XML 声明、样式及 Python 临时目录的常见用法。未检出匹配的 Java 业务片段。
- 对照耳机控制通道、握手、模式设置、普通广播和充电盒解析逻辑。协议字段与固定命令有相同处。测试中原有的公开广播示例已替换为合成数据，身份密钥示例也已改用人工测试值。未重新引入通过 LibrePods 转发指令的开关或代码。
- 局限包括取样范围和匹配方法。短段、重命名、跨语言改写及未选取的来源可能漏检。未鉴定 AI 输出的独创性或权属，也未进行专利、商标注册、各地区上架政策等专项审查。若后续发现实质性复制，应复核对应上游的许可或替换相关实现。

## 三、发布验证

- 安装包签名和对齐校验通过。最低、目标和编译 SDK 均为 37。权限与 0.5.0 一致，未申请互联网、网络状态或 Wi-Fi 权限。
- 99 项逻辑检查和 23 项 Android 17 框架测试通过，含 GPL 与 Apache 离线许可页测试。
- 项目发起人反馈，小米 14 Ultra 与三星 Galaxy Z Flip6 均在 Android 17 上通过真机测试。反馈未注明具体版本和逐项结果。核查环境未独立复测真机。
- 公开文件不包含签名私钥、设备密钥导出、用户截图或原始诊断日志。构建使用本地密码输入或环境变量，应用中出现的密钥输入逻辑用于用户本机。

组件说明及许可范围见 [THIRD_PARTY.md](THIRD_PARTY.md)。这份工程核查记录不能保证不存在侵权，也不能替代法律意见。
