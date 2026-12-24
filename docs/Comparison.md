# 三款参考应用与 PodsLink 的取舍

## 核心结论

三款程序都能提供连接状态与交互设计的参考。它们显示的多点、双连接或无缝连接开关，依赖各自耳机、厂商蓝牙栈或配套服务。现有证据不足以证明这些开关能让 AirPods Pro 3 在两部 Android 手机上同时保持可用的音乐连接。

随听 0.7.0 保留两台手机之间的蓝牙控制通道。旧机确认放开耳机后，新机再请求接入。手机之间只交换控制消息和必要状态，不中转声音。连接失败时保留手动入口。

## 样本与证据范围

| 应用 | 版本与应用 ID | 目标 API | DEX / 类定义 |
| --- | --- | --- | --- |
| 欢律 HeyMelody | 17.8.1 · com.heytap.headset | 36 | 3 / 16,967 |
| 小米耳机 | 1.39.0 · com.mi.earphone | 36 | 12 / 63,306 |
| Galaxy Buds Manager 插件 | 2.1.26031351 · com.samsung.accessory.fridaymgr | 35 | 1 / 1,937 |

用户提供的三份文件为发布 APK，没有相应的原始业务源码工程。对随听检查原始 Java、清单、资源和测试。对样本用 Android Build Tools 查看清单、资源、DEX 类表与反汇编，从蓝牙 API、回调、界面字符串逆向定位相关方法。逐项对照调用上下文，未将资源字符串直接当成执行结果。类定义数包括依赖库，仅供识别样本，无法衡量速度、耗电或代码质量。

未运行三款厂商应用，未连接配套耳机，未取得原厂协议、射频抓包或设备功耗曲线。混淆标识仅对表中版本有效。插件宿主、固件、系统进程和未提供的分包可能执行其他逻辑。以下区分可查的静态行为、由此得到的设计判断和随听实际改动。

## 01　欢律

**连接与协议。** 在 classes3.dex 中，BluetoothService$a.handleMessage 可见扫描配置和启停，H8.a$b.handleMessage 创建 RFCOMM 服务套接字并连接，F8.i.d 与 F8.i.l 涉及 GATT 连接和特征通知。HeadsetCoreService$b.a 包含设备地址检查、PacketFactory、包异常状态与 PacketTimeoutProcessor。这解释了为什么界面可以把设备发现、控制连接、命令结果分别展示。不能由此断定所有耳机型号都走同一条链路。

**多点与交互。** MultiConnectInformationElement 提供地址、是否本机和连接状态。协议层 commands.k.M 处理多连接和优先级结果，Ic.j.accept 核对高优先级设备操作的返回值，Ic.p 维护连接中的设备与超时任务。资源中能区分当前设备、优先设备、重连、超时及佩戴暂停。优点是用户能分辨“正在请求”和归属已改变。代价是依赖耳机报告设备列表及优先级，没有相应的设备协议就无法复用这一控制面。

**后台与取舍。** 清单及调用中有 KeepAliveBgService、KeepAliveFgService、KeepAliveJobService 和电量通知更新。服务分工有助于恢复，不过多项后台职责可能增加唤醒，静态分析无法判断实际占空比。随听采用请求、回报、超时分离的交互，补发解除临时忙碌的状态，给模式与桌面添加提供明确结果。只保留原有监听服务体系，不引入多套后台任务或优先设备私有命令。

## 02　小米耳机

**连接与协议。** classes11.dex 的 ua.c.z、ua.c.t 有 GATT 调用，ua.i$e.a 使用 RFCOMM，ua.d.b 涉及扫描。classes7.dex 的 DeviceConfigMultipointConnection 可见 RCSP CommonConfig 的模式读写。classes10.dex 的 DeviceSetMoreVM.setMultyConnection_aroundBody4 检查目标设备、获取设备设置及功能配置、调用 IFunctionConfig.setSwitch，并用结果回调处理变化。它们属于不同适配路径，不能假设每台设备都使用 RCSP。

**双机与状态。** DeviceSetMoreFragment 处理 DUAL_CONNECTION_SYNC，sendBroadCastToMiui 可向 com.xiaomi.bluetooth 定向发送耳机多连接状态变化。HandleTargetInfoHelper.notifyElectricInfo 按设备标识区分左右耳、盒和未知值。DeviceConfigWearDetection 分离佩戴设置。DeviceSetMoreVM.isCalling 检查通话音频，MultiDisconnectEdrStrategy 考虑已连接设备上限和设备归属。优点是先判断能力和目标，再执行操作，能减少把另一个音频设备当成目标的机会。

**后台与取舍。** classes8.dex 的 keepalive.google.a.a 有伴生设备出现观察，KeepAliveForegroundService 包含最简通知构建和取消逻辑。包内声明了 BLUETOOTH_PRIVILEGED 和 ACCESS_BACKGROUND_LOCATION，清单本身不能证明运行时获准。随听使用公开的伴生设备关联、前台服务、目标身份过滤、单独的通话与媒体状态。保留原有权限集，不发送小米内部同步广播，不仿造厂商设备能力。即使运行在小米 14 Ultra，独立 App 也不能据此假定拥有系统应用权限。

## 03　Galaxy Buds Manager

**连接与协议。** 该包是设备管理插件。Z0.d.run 创建 RFCOMM 套接字并调用连接，Z0.e 取得输入输出流。Y0.l.a 处理 SPP 失败、重试计数及断开。MainService.m 路由普通状态、扩展状态及佩戴信息。Y0.e.e 中能找到 SPP 角色变化与完成事件。角色变化可能涉及耳机内部角色，不能单凭这两个事件认定有两条手机音频连接。

**交互与音频。** BluetoothReceiver 涉及 HFP 状态和第二设备地址，Y0.n.onServiceConnected 与 a1.b.z0 检查通话音频。t1.a.a 有三星的 semGetActiveStreamDevice 扩展。a1.b.P0、Q0 保存分耳电量，Y0.c.handleMessage 处理佩戴。SettingsSeamlessConnectionActivity.c0 和相关资源把无缝连接设置、开关与提示分开。优点是控制链路异常和实际音频路由可以分别诊断。弱点是部分能力依赖系统扩展与宿主，单独拿到插件无法还原这一整套行为。

**后台与取舍。** 清单包括 MainService、SysNotificationListener，字节码可见伴生关联。长连接、重试和通知监听可能产生额外唤醒，无法从静态文件确认次数。随听独立实现连接、播放、通话、手机间通道分层显示，按分项保存电量和时间，给短暂残留的通话连接留出退出机会。没有接入三星私有扩展，也没有把插件的角色变化当作切换许可。

## 哪些可以迁移

| 需求 | 处理 | 实现依据 |
| --- | --- | --- |
| 设备归属、操作中、失败原因 | 采用设计方法 | 主界面显示当前连接，双机页区分另一端和最近记录，诊断页看真实链路 |
| 多点优先级 | 在两台手机上独立实现 | 用现有已配对 RFCOMM 通道协商，保留手动接管，保护通话和其他输出 |
| 佩戴与电量 | 按 AirPods 数据源重写判断 | 使用既有直读、带标签的标准服务、系统信息与身份匹配广播，未知保留为空 |
| 降噪控制 | 保留原有独立实现 | 仅把硬件实际报告的模式作为当前模式，厂商命令与 AirPods 不通用 |
| 后台恢复和通知 | 沿用系统公开机制并减少扫描 | 设备出现、连接变化、播放变化触发。无固定心跳，不声称可以绕过系统冻结 |
| 系统级真多点与静默固定组件 | 保留系统限制 | App 没有通用的强制多点开关。桌面决定是否接受添加，也可能要求用户确认 |

## Android 17 的实际边界

1. [Apple 的自动切换说明](https://support.apple.com/zh-cn/104988)要求兼容设备、相应系统和启用双重认证的同一 Apple 账户。公开资料没有提供让普通 Android 应用加入该切换机制的接口。自动音源切换与两路同时混音也属于不同能力。
2. [BluetoothDevice.connect 和 disconnect](https://developer.android.com/reference/android/bluetooth/BluetoothDevice) 为异步请求，需蓝牙连接权限，并要求特权权限或目标设备伴生关联。随听采用用户授权关联。请求得到接受后继续观察媒体连接 A2DP 与通话连接 HFP。系统已连上仍有可能遇到播放器缓冲、短暂外放或厂商路由选择。
3. [蓝牙后台工作](https://developer.android.com/develop/connectivity/bluetooth/ble/background)允许使用设备出现事件和适用的前台服务。厂商省电策略、强制停止、权限撤回仍可影响唤醒和后续控制。[静默通知设置](https://developer.android.com/reference/android/app/NotificationManager)可能影响状态栏数字可见性。
4. [AppWidgetManager.requestPinAppWidget](https://developer.android.com/reference/android/appwidget/AppWidgetManager#requestPinAppWidget(android.content.ComponentName,%20android.os.Bundle,%20android.app.PendingIntent))的返回值只说明桌面支持请求。用户取消时应用可能收不到响应。系统应用锁、受限工作资料或桌面策略都可能阻止添加。随听不申请桌面宿主绑定权限。
5. 现有项目保留了尝试访问非公开经典蓝牙控制接口的可选实现。该通道可能被系统或固件拒绝。耳机控制和两机协商相互独立。模式控制失败时，可主动打开系统耳机详情或使用耳机柄。无障碍辅助仅用于用户明确发起的系统详情操作。

## 许可与样本校验

本次使用三款应用的功能观察结果，未复制或随包分发厂商代码、反编译文本、资源或专有 SDK。随听项目继续使用 GPL-3.0-only，已有 AndroidHiddenApiBypass 6.2 继续保留 Apache-2.0 授权、版权说明及对应源文件。源码包包含构建脚本、测试、许可证与本次修改日期。签名私钥独立保管。

| APK 样本 | SHA-256 |
| --- | --- |
| 欢律 · base.apk | 4166fba4f1715a0d08fee78752491fbca1c3427385c424f8ec4657c9ad4c1dc0 |
| 小米耳机 · base(1).apk | e9552e0d3abd7d4375f90a9343594a7cf35bf80a3ea95b2eb3bf45ba28619b27 |
| 三星 · fridaymgr | 41e9ddf3344fc3f894e7aaad05e82959314c0a80e046bee2fd9dd26462fa7e00 |
