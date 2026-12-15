# 随听的蓝牙连接与交接流程

两台手机各自管理本机的音频路由。手机之间通过蓝牙交换控制消息，耳机的电量和听音模式由当前连接的手机读取。

## 模块分工

| 模块 | 职责 | 故障处理 |
| --- | --- | --- |
| Monitor | 前台服务负责生命周期，按所选设备分发连接、播放和权限事件 | 交出耳机前停止本机电量服务、扫描与耳机控制，保留手机间通信。手动停止后不自动拉起。 |
| Peer、PeerWire | 在已配对且互选的手机间建立加密 RFCOMM 连接。一条连接可双向传输固定长度的请求、应答和接入回执。并发拨号时两端按相同顺序保留连接。 | 读取和写入分开。播放、自检或回连检查按需发起通信。空闲 75 秒后释放通道，离线时不进行周期性重拨。已发出的交接请求不重发。 |
| Handoff、Players、Routes | 媒体会话和音轨检测触发交接。旧机暂停并确认断开，新机请求连接，使用 A2DP 状态确认。 | 通话、其他音频输出、暂停超时、耳机不一致、取消播放均有保护。旧机收到明确失败回执后尝试取回，丢失回执时避免盲目抢回。 |
| HeadsetPort、ModeChannel、ModeIntent | 只对当前配对并已连接的目标耳机建立经典蓝牙控制通道。串行发送握手、订阅、密钥请求和用户选择的模式。 | 成功握手可以独立激活模式控制。断开清除旧命令，最后一次点按有效期 14 秒。仅真实模式回报更新勾选。 |
| PowerReader、Radar、CaseFrame、Store | 每次连接都检查电量。分开处理耳机直读、标准服务、带部件标签的系统缓存、普通与加密广播。 | 按部件记录时间与来源。缓存不覆盖已存的耳机实测值。手机只上报整体电量时单列。控制失败不影响手机间交接。 |
| Vault、PodKeys | 通过 Android Keystore 封装本机选中耳机的 IRK 和 ENC | 不在双机消息中传输密钥。仅在选中设备和密钥材料一致时使用精确数据，充电盒另做布局检查。 |
| Home、SystemDetail | 原生界面、双机自检、诊断、色盘和二级页面。直连失败时用户可主动打开系统详情。 | 无障碍辅助保留为可选操作，需用户手动启用并指定这副耳机及操作，有效 25 秒。没有向其他耳机控制应用转发指令的入口。 |
| Languages、UiText、LocaleRefresh | 使用 Android LocaleManager 和 localeConfig，选择跟随系统时清空应用语言列表。状态在显示时翻译，旧记录无需改写。 | 语言变化刷新当前界面、服务通知和桌面组件。界面重建保留当前页，避免重复触发打开应用时的连接。 |
| BatteryWidget | 16 个原生 AppWidgetProvider 通过 RemoteViews 使用 8 个布局，按桌面提供的尺寸选择。同次刷新复用三项读数。 | 缺少尺寸列表时提供响应式布局。启动器不支持应用内固定小组件时提示手动添加。更新周期为零，组件不发起蓝牙操作。 |

双机自检传输所选耳机地址、权限和连接状态。蓝牙承载控制消息，音频由系统路由。安装包不声明互联网、网络状态和 Wi-Fi 权限。位置权限用于获取完整蓝牙扫描结果，无坐标查询。诊断只显示计数、状态和异常类型。


## 后台连接与省电策略

- 系统伴生设备出现事件按关联 ID 分流。运行中的服务直接接收目标耳机信号，冷启动由 RESTORE 携带该 ID。蓝牙开启和所选设备的 ACL 连接也会进入事件合并流程。音频连接以 A2DP 状态为准。
- 双机待机只发 CHECK，STATUS 的掩码 0x04 表示已连接，0x08 表示忙或音频服务状态未知。实际媒体开始才走 TAKE 协商。NO_CONTACT 是本地状态，不能作为远端回执接收。只有发出 TAKE 前没有建起双机通道时才允许播放触发的离线直连。此前已送达或结果未知的请求不会自动重发。
- 单机在耳机不可达时，连续播放触发的自动连接失败后分别等待 30 秒、90 秒和 5 分钟。等待期间不设定时拨号任务。新耳机信号和手动接入能跳过等待。双机离线时等待时间上限为 15 秒。
- 自动电量补读采用 8 秒低功耗扫描窗口。前台展示电量的扫描窗口上限为 20 秒。佩戴备用扫描仅在有媒体控制权限、未收到直连佩戴状态且有播放或摘耳恢复需求时运行，无有效耳机帧 30 秒后停止。手动近场诊断仍可使用 12 秒快速扫描。自动扫描按型号与充电盒前缀过滤，可能遗漏非标准排列的广播。
- 30 秒内相同的耳机直读电量包不重复写入。电量或充电状态变化立即处理。

## 自动切换时序

以下以 A 正在播放、B 开始播放为例。反向切换时，两台手机互换角色。

```mermaid
sequenceDiagram
    participant B as 手机 B
    participant A as 手机 A
    participant P as 耳机
    B->>A: 申请接管
    A->>A: 核对目标、通话与播放状态
    alt 允许交接
        A->>A: 暂停播放器并等待确认
        A->>P: 释放音频连接
        A-->>B: 通知已释放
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


- [Android BluetoothDevice](https://developer.android.com/reference/android/bluetooth/BluetoothDevice) 与 [BluetoothSocketSettings.Builder](https://developer.android.com/reference/android/bluetooth/BluetoothSocketSettings.Builder)
- [CAPod 的控制通道兼容性记录](https://github.com/d4rken-org/capod/issues/538) 与 [Pro 3 报文样本](https://github.com/d4rken-org/capod/blob/5143b0607cedf9af2f50f1ca37558e517affb235/app/src/test/java/eu/darken/capod/pods/core/apple/aap/devices/airpods/AirPodsPro3AapSessionTest.kt)
- [独立充电盒及耳机广播布局](https://github.com/stuffz/airpods/blob/main/docs/ble.md) 与 [实测记录](https://github.com/stuffz/airpods/blob/main/docs/ble-research.md)
- [Android 接口兼容库](https://github.com/LSPosed/AndroidHiddenApiBypass) 与 [Maven Central 发布元数据](https://repo.maven.apache.org/maven2/org/lsposed/hiddenapibypass/hiddenapibypass/6.2/hiddenapibypass-6.2.module)
