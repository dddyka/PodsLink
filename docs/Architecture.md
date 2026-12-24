# 随听双机 0.7.1 的蓝牙连接与交接流程

两台手机各自管理本机的音频路由。手机之间通过蓝牙交换控制消息，耳机的电量和听音模式由当前连接的手机读取。

## 苹果的流程与 Android 17 的边界

Apple 公开说明，同一账户及双重认证用于自动切换，系统根据播放或通话需求协调音频路由。开发者文档中的 AVAudioRoutingArbiter 描述了操作系统如何接受播放和录音请求。AudioAccessoryKit 展示了第三方配件如何向苹果系统报告音源和佩戴状态。这些资料没有提供安卓加入 AirPods 自动切换组的接口，也不足以还原 iPhone 与 iPad 的完整通信过程。

公开的第三方实现表明，让耳机同时保留两路设备连接涉及蓝牙设备标识和系统层支持。相关项目在 Android 使用系统级模块，有 Android 17 和 AirPods Pro 3 连接反复断开的个案。此版本保留手机系统原有身份，不安装系统模块。沿用耳机控制通道只处理已有的电量、佩戴和听音模式功能。双机交接独立于该通道。

双机控制走互选、已配对手机的安全 RFCOMM。Android 17 的 BluetoothDevice.connect 和 disconnect 都是异步请求，需蓝牙连接权限和关联这副耳机的伴生设备授权。系统负责音频连接和播放路由。应用无法保证交接期间零停顿，也不能保证新设备在切换前不外放。

## 模块分工

| 模块 | 职责 | 故障处理 |
| --- | --- | --- |
| Monitor | 前台服务负责生命周期，按所选设备分发连接、播放和权限事件 | 交出耳机前停止本机电量服务、扫描与耳机控制，保留手机间通信。手动停止后不自动拉起。 |
| Peer、PeerWire | 在已配对且互选的手机间建立加密 RFCOMM 连接。一条连接可双向传输固定长度的请求、应答和接入回执。并发拨号时两端按相同顺序保留连接。 | 读取和写入分开。播放、自检或回连检查按需发起通信。空闲 75 秒后释放通道，离线时不进行周期性重拨。已发出的交接请求不重发。 |
| Handoff、PlaybackGate、Players、Routes | 媒体会话和音轨检测触发交接。旧机暂停并确认断开，新机请求连接，使用 A2DP 状态确认。 | 通话、其他音频输出、暂停超时、耳机不一致、取消播放均有保护。旧机收到明确失败回执后尝试取回，丢失回执时避免盲目抢回。 |
| HeadsetPort、ModeChannel、ModeIntent | 只对当前配对并已连接的目标耳机建立经典蓝牙控制通道。串行发送握手、订阅、密钥请求和用户选择的模式。 | 成功握手可以独立激活模式控制。断开清除旧命令，最后一次点按有效期 14 秒。仅真实模式回报更新勾选。 |
| PowerReader、Radar、CaseFrame、Store | 每次连接都检查电量。分开处理耳机直读、标准服务、带部件标签的系统缓存、普通与加密广播。 | 按部件记录时间与来源。缓存不覆盖已存的耳机实测值。手机只上报整体电量时单列。控制失败不影响手机间交接。 |
| Vault、PodKeys | 通过 Android Keystore 封装本机选中耳机的 IRK 和 ENC | 不在双机消息中传输密钥。仅在选中设备和密钥材料一致时使用精确数据，充电盒另做布局检查。 |
| Home、SystemDetail | 原生界面、双机自检、诊断、色盘和三级页面。直连失败时用户可主动打开系统详情。 | 无障碍辅助保留为可选操作，需用户手动启用并指定这副耳机及操作，有效 25 秒。没有向其他耳机控制应用转发指令的入口。 |
| Languages、UiText、LocaleRefresh | 使用 Android LocaleManager 和 localeConfig，选择跟随系统时清空应用语言列表。状态在显示时翻译，旧记录无需改写。 | 语言变化刷新当前界面、服务通知和桌面组件。界面重建保留当前页，避免重复触发打开应用时的连接。 |
| Appearance、StylePicker | 分别保存应用和小组件的风格、颜色与玻璃不透明度。外观选择器按需创建。预览使用临时数据。 | 旧版有自选颜色时保留原色。更新样式不触发蓝牙交接。 |
| Backdrop、WallpaperGlass | 由系统管理壁纸和全屏模糊，仅在支持时启用。关掉动态模糊或离开窗口后取消相关标志。 | 默认使用静态云朵曲线和纯色标题栏。壁纸透出仅在主动启用时生效。 |
| MeterArt、ChargeDial | 应用与组件共用耳机和电量指示图形。同一快照最多生成 3 张 144 × 144 的电量图和 3 张 160 × 10 的电量条。 | 文字、读数时间与无障碍描述保留为系统控件。缩放不会引入后台定时器。 |
| BatteryWidget、WidgetPin | 16 个原生 AppWidgetProvider 通过 RemoteViews 使用 8 个布局，按桌面提供的尺寸选择。同次刷新复用三项读数。 | 缺少尺寸列表时提供响应式布局。发起固定请求前记录同一提供者的已有编号，回执、系统更新及回到页面时复核新增编号。小米系列 4.5 秒、其他设备 12 秒后未确认则显示进一步操作。更新周期为零，组件不发起蓝牙操作。 |

双机交换所选耳机地址、授权、连接、是否通过耳机播放、是否正在通话和通道保持偏好。没有心跳消息，也不传输媒体内容。蓝牙承载控制消息，音频由系统路由。安装包不声明互联网、网络状态和 Wi-Fi 权限。位置权限用于获取完整蓝牙扫描结果，无坐标查询。诊断只显示计数、状态和异常类型。


## 后台连接与省电策略

- 系统伴生设备出现事件按关联 ID 分流。运行中的服务直接接收目标耳机信号，冷启动由 RESTORE 携带该 ID。蓝牙开启和所选设备的 ACL 连接也会进入事件合并流程。音频连接以 A2DP 状态为准。
- 0.7.0 沿用 0.6.0 的服务 UUID 和协议版本。STATE 仅报告状态。0x01 和 0x02 表示耳机管理和媒体授权，0x04 表示已连接，0x08 表示忙或系统状态未知，0x10 表示正在播放，0x20 表示通话保护，0x40 表示保持通道。消息为 16 字节，包括类型、序号、耳机地址和标记。STATE 无权触发释放，也不能替代请求应答。仅显式切换或开始播放时会发送 TAKE。打开应用先发 CHECK。对方未连接且已就绪时可本地连接。若是已授权、已连接且没有检测到播放的对端，按设置选择是否发送专用 IDLE 请求。该请求沿用旧的报文类型，不再将已连接统一映射为占用。旧版会拒绝空闲释放。
- 两边启用保持通道、至少一边连接耳机并播放时，保持手机间的控制连接。自动预连在进入播放状态后尝试一次，最短间隔 90 秒。连续的状态更新合并 100 毫秒。没有定期查询，空闲 75 秒后断开通道。手动自检和实际交接不受预连间隔限制。
- 播放开始事件先等 340 毫秒再确认，合并媒体会话与音轨事件。单次交接不重发已送出的 TAKE。普通离线或无耳机失败后的等待依次为 30 秒、90 秒和 5 分钟。忙碌拒绝后短暂等待。等待期结束本身不会触发连接。若确有新播放且在 TAKE 发出前检测到通话或忙碌状态，会保留最多 20 秒的待处理意图。收到状态解除事件时，仍在播放才会继续一次。手动操作及新出现的耳机信号可重新尝试。NO_CONTACT 仅在未接触到对方时本地生成。只有用户明确点按“切到本机”且尚未联系上对端才可离线直连。
- A2DP 和可用的 HFP 均断开后检查 BR/EDR。若 ACL 仍在，最多额外等 450 毫秒，期间断开事件可立即结束等待。仅为明确交接后仍没有接入的新手机保留一次受条件限制的本地重试。控制连接丢失时不自动反抢。若暂停期间已丢失控制链路，会中止断开。
- 失败说明只写入应用内状态。保留低重要性的监听通知。手动选择蓝牙设置时才从切换页面跳出。系统可能自行发出蓝牙或权限通知。同签名 0.6.x 可直接升级。并排保留的 0.5.x 需停掉监听。
- 自动电量补读采用 8 秒低功耗扫描窗口。首页、电量详情和电量与模式检测的可见扫描窗口上限为 12 秒，两次启动至少间隔 12 秒。设置和组件外观页不单独开启。佩戴备用扫描仅在有媒体控制权限、未收到直连佩戴状态且有播放或摘耳恢复需求时运行，无有效耳机帧 30 秒后停止。手动近场诊断仍可使用 12 秒快速扫描。自动扫描按型号与充电盒前缀过滤，可能遗漏非标准排列的广播。
- 30 秒内相同的耳机直读电量包不重复写入。电量或充电状态变化立即处理。

## 空闲交接与通知

- 双机开启后，只有耳机首页在前台且自动打开连接已开启时才触发空闲检查。遇到忙碌会等 950 毫秒复查一次。手机间没有固定轮询。纯后台出现事件只允许上次持有者检查未连接状态。
- 旧手机收到 IDLE 后检查当前配对、管理授权、可用媒体连接、播放会话、系统音频、通话模式、HFP 音频及其他输出。检查开始和 1.2 秒后都要通过。期间的活动变化会使本次检查失效。若任一方关闭空闲交接，不会发起或接受这种释放。
- 旧手机不发送暂停指令。确认断开后，沿用 YIELDED 和 RECEIPT 流程。明确失败后才可尝试取回。切换成功后有 15 秒的被动反向交接保护。真实播放和手动切换仍可发起新的协商。
- 当前耳机状态、另一台的实时标记、上一次交接记录分别展示。CHECK 返回的消息只描述双方选择的耳机是否一致。连接变更通过 STATE 同步，媒体传输状态和媒体连接分别从 Android 获取。
- StatusBattery 只使用本次连接中的可用数据。分项优先，充电盒从不作为耳机数字。普通广播有效 90 秒，其他报告超过 90 秒在通知内标出“上次”，10 分钟后移除。更改合并 180 毫秒，同一 ID 的静默前台通知就地更新，数值无变化时不重复推送。状态栏不启动额外蓝牙扫描。数字采用 101 个本地矢量小图标，是否在系统栏显示由通知权限、静默图标设置和厂商界面决定。

## 0.7.1 的界面与桌面行为

- Home 的系统栏和挖孔安全区由窗口内边距提供。标题和正文独立布局，标题区只保留一个标题控件。Backdrop 在绘制时覆盖原区域，顶部始终不透明。壁纸混合需要用户开启。
- Appearance 使用 systemNight、appStyle 和 lastDayStyle 记录自动模式、固定风格和白天偏好。LocaleRefresh 独立记录语言和夜间模式，避免两者互相干扰。桌面组件只有在选择跟随应用时才会应用夜间覆盖。
- WidgetPin 调用原生 requestPinAppWidget，使用已有的 previewLayout。初次请求带私有、单次回执。明确拒绝时允许一次无回执兼容调用。桌面报告已受理后，不会自动重复投递。小米系列在用户主动重试未确认的相同尺寸时省略预览和回执参数。记录请求前已有的组件编号，收到回执、提供者更新、前台短时复核或从系统设置返回时，检查是否多出新的编号。
- LauncherAccess 仅在主动点击时打开厂商授权页。若无法打开则尝试当前应用详情页。声明 INSTALL_SHORTCUT 是为兼容部分小米系统的权限检查，不发送安装快捷方式广播，不调用绑定桌面组件的特权接口。
- 参考 [Android 固定组件流程](https://developer.android.com/develop/ui/views/appwidgets/discoverability)、[小米其他权限说明](https://www.mi.com/my/support/faq/details/KA-497760/) 和 [小米桌面无提示的设备案例](https://stackoverflow.com/questions/57781688/app-widget-dialog-from-activity-not-showing-in-redmi-phones)。案例用于兼容性排查，未在当前澎湃 OS 真机确认具体原因。

## 沿用 0.7.0 的状态处理

- Peer 对 CHECK 返回的临时 BUSY 记下对端实际看到的值，在事务结束、回执或超时后按变化发送 STATE。只读自检不互相制造忙碌。自动请求在实际发送 TAKE 前因临时忙碌延后时，仍在线的连接可追加一次 1.35 秒只读检查。没有得到肯定应答时不自动接管。
- 打开应用使用独立的 CHECK 和 IDLE 流程。开启 protectPlayback 后，播放触发也先做 CHECK。对方仍持有耳机时仅申请 IDLE，交出方复核是否允许空闲交接。活动播放最多保留一次等待状态变化后重新协商的机会。不会退回强制接管。显式控制沿用 TAKE。
- WearDebounce 在直读流第一帧只建立基线。摘下和戴回的稳定时间为 220 毫秒与 350 毫秒。蓝牙广播由 WearEdges 单独判断，需要身份匹配和连续一致帧。断开时清除待执行边沿。
- ModeChannel 允许首个握手回复分段到达，命令合并窗口 135 毫秒，仅匹配当前选择且已开始写入的回报才解除等待。约 4 秒无匹配回复时提示未确认。UI 保留真实回报，未连接时清空待选。
- Store 按部件保存来源。BAS 与系统缓存分开，未验证归属的同型号广播只参与诊断。Monitor 共享状态栏与组件的失效时间，通知先到期时也执行到期重绘。Activity 的刷新提示只认可本次新增的有效报告。
- Motion 的按压和松开使用 75 与 145 毫秒，页面过渡 175 毫秒，动画不决定功能完成状态。使用系统动画设置并将短提示放到页面内。玻璃使用本地绘制与可选系统模糊。系统深色覆盖只改变当前显示，保留手动配色。

## 自动切换时序

以下以默认策略下 A 正在播放、B 开始播放为例。反向切换时，两台手机互换角色。

```mermaid
sequenceDiagram
    participant B as 手机 B
    participant A as 手机 A
    participant P as 耳机
    B->>A: 申请接管
    A->>A: 核对目标、通话与播放状态
    alt 允许交接
        A->>A: 暂停播放器并等待确认
        A->>P: 释放媒体与通话连接
        A-->>B: 检查链路后确认释放
        B->>P: 请求连接
        alt 本机确认已接入
            B-->>A: 接入成功
        else 本机确认接入失败
            B-->>A: 交接失败
            A->>P: 在条件允许时尝试取回
        end
    else 条件不满足
        A-->>B: 拒绝交接
    end
```

蓝牙连接状态只能证明系统已连接设备。要判断播放器是否缓冲结束、声音是否走耳机，还需要实际试听。应答丢失时不会立即反复抢连。

## 参考资料

- [Apple 自动切换条件](https://support.apple.com/zh-cn/104988)、[音频路由协调](https://developer.apple.com/documentation/avfaudio/avaudioroutingarbiter)、[配件状态上报](https://developer.apple.com/documentation/AudioAccessoryKit) 与 [非 Apple 设备的连接方式](https://support.apple.com/zh-cn/guide/airpods/-dev499c9718b/web)
- [Android 连接两台蓝牙设备](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)、[A2DP](https://developer.android.com/reference/android/bluetooth/BluetoothA2dp)、[HFP](https://developer.android.com/reference/android/bluetooth/BluetoothHeadset) 与 [应用签名和升级](https://developer.android.com/studio/publish/app-signing)
- 第三方资料仅作可行性参考，包括 [LibrePods 特性与限制](https://github.com/librepods-org/librepods#multi-device-connectivity) 和 [Android 17 连接反复中断的个案](https://github.com/librepods-org/librepods/issues/700)。本版不通过该应用转发指令。

- [Android BluetoothDevice](https://developer.android.com/reference/android/bluetooth/BluetoothDevice) 与 [BluetoothSocketSettings.Builder](https://developer.android.com/reference/android/bluetooth/BluetoothSocketSettings.Builder)
- [CAPod 的控制通道兼容性记录](https://github.com/d4rken-org/capod/issues/538) 与 [Pro 3 报文样本](https://github.com/d4rken-org/capod/blob/5143b0607cedf9af2f50f1ca37558e517affb235/app/src/test/java/eu/darken/capod/pods/core/apple/aap/devices/airpods/AirPodsPro3AapSessionTest.kt)
- [独立充电盒及耳机广播布局](https://github.com/stuffz/airpods/blob/main/docs/ble.md) 与 [实测记录](https://github.com/stuffz/airpods/blob/main/docs/ble-research.md)
- [Android 接口兼容库](https://github.com/LSPosed/AndroidHiddenApiBypass) 与 [Maven Central 发布元数据](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.module)

- [桌面固定回执](https://developer.android.com/reference/android/appwidget/AppWidgetManager#requestPinAppWidget(android.content.ComponentName,%20android.os.Bundle,%20android.app.PendingIntent)) 和 [蓝牙后台工作](https://developer.android.com/develop/connectivity/bluetooth/ble/background)
- [Android 前台服务通知权限](https://developer.android.com/develop/ui/views/notifications/notification-permission)、[通知小图标](https://developer.android.com/reference/android/app/Notification.Builder) 和 [静默通知设置](https://developer.android.com/reference/android/app/NotificationManager)
