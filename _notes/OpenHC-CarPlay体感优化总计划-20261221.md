# OpenHC × 银河 L6：CarPlay 体感优化总计划

更新时间：2026-12-21 21:20（CST）  
当前版本：OpenHC **0.3.16-android6（426）**  
约束：车机不能长时间占用；优先做可离线完成的代码、单元测试和日志分析；触摸按用户要求排后；不做 90 帧；不盲目追 WiFi 信道。

## 1. 当前基线与已确认事实

| 项目 | 数据 / 状态 |
|---|---|
| 车机 | 银河 L6，`FS12_A1` / `IHU040G`，Android 9；8 核 loadavg 常约 20–23 |
| 当前无线 | 车机自带热点 5 GHz（149 信道）；之前测过 5 GHz 直连 RTT 约 3 ms |
| OpenHC 426 | 已安装；当前选「顺滑+」，日志确认最多扣 6 帧 |
| MediaTek 解码键 | 424/425/426 已被接受，启动档位 0；`vdec-lowlatency=1` + `vendor.mtk...` |
| 视频（426 顺滑+） | 输入约 55–64 fps，解码约 55–62 fps，上屏回调约 50–58 fps；解码平均约 9–22 ms、积压 0–3 |
| 深缓冲效果 | 「顶替」从每 5 秒 2–17 降到 0–4；代价是「节拍多等」约 20–76 ms、最多约 100 ms |
| 音频 | 媒体 PCM 48 kHz/2 声道，AudioTrack 低延迟输出固定关；总延迟约 274–345 ms（旧会话有到 500 ms） |
| WiFi | 最近 ping 约 3.3 ms、0 丢包；不是当前主要瓶颈 |
| 解码 | MediaTek 键被接受，但平均解码耗时很低；不是当前主要瓶颈 |
| CPU | 百度语音助手约 53%，OpenHC 约 6%，loadavg 约 21；后台负载是抖动候选 |
| 原方控 | 本车没有 `com.geely.inputservice`；有 `com.flyme.auto.keyserver`；未实车按键抓日志 |
| 已拉日志 | `openhc-诊断日志-20261221-2100.txt`（约 1.2 MB），含 423–426 各轮 |

## 2. 当前瓶颈排序

1. **视频源帧间隔抖动 + 车机调度**：解码和 WiFi 已基本排除；深缓冲可以吸收抖动，但用额外延迟换。
2. **音频约 300 ms 的固定缓冲**：低延迟输出在投屏时被固定关闭；这是整体“慢半拍”感的最大已知软件延迟。
3. **触摸路径未测、未优化**：iAP2/HiCar UIBC 路径与 CarPlay 不同；当前没有触摸链路实测数据。
4. **车机高负载**：loadavg 约 21、语音助手占 CPU；可能放大输入抖动和显示调度抖动。
5. **原方控**：OpenHC 目前只接标准 Android 媒体键，未接本车的 Flyme 按键服务；可能无法用原车方向盘控制投屏。

## 3. 总路线图

| 编号 | 工作项 | 目的 | 离线/车测 | 当前状态 | 验收 |
|---|---|---|---|---|---|
| P0 | 日志分析 + 指标补齐 | 把 423–426 各档位/网络的数据统一对比；补 `decode p50/p90`、`late`、音频缓冲分位、触摸到下一帧 | 离线；现有日志已拉 | 进行中 | 生成一份按时间/模式/网络的统计和基线图 |
| P1 | 音频低延迟档 | 降低 250 ms 起播、150 ms 音轨、硬件约 130–160 ms 的总延迟；对比欠载 | 离线代码 + 极短车测 | 待开始 | 音频总延迟明显下降，欠载可接受；可与默认切换 |
| P2 | 视频源时间戳 + 自适应缓冲 | 参考 DiPlay，用 HiCar 帧时间戳映射到车机时钟，减少固定 6 帧的 20–76 ms 代价；触摸时可动态降缓冲 | 离线开发 + 仿真 + 短车测 | 待开始 | 同抖动下上屏率不降、平均多等明显下降 |
| P3 | 触摸路径 | `TCP_NODELAY`、输入队列优先级、触摸→下一帧探针、端到端测量；参考 CarPlay HID/事件通道的低延迟写法，但协议不能照搬 | 离线代码；端到端需短暂车测 | 已列入计划，未实施 | 触摸到画面延迟可测、可比较 CarPlay |
| P4 | 原方控桥接 | 确认 Flyme keyserver 是否能向普通应用发标准键；必要时做 Flyme/系统输入监听适配 | 代码离线，按键需实车 | 初查完成；待按键验证 | 媒体键/语音键可明确控制或确认不支持 |
| P5 | CPU / 链路 / 有线对照 | 关后台语音/地图；热点 vs 直连；扫描暂停；USB 有线 | 大部分需短车测 | 待开始 | 找到抖动与 CPU 的相关性；验证有线是否显著更稳 |
| P6 | MediaTek 解码优化 | 降低解码内部缓存 | 已做 | 424 已接受；426 继续生效 | 维持档位 0，不盲目加更多 MTK 参数 |
| P7 | CarPlay 参考与测量 | 继续看 DiPlay/LIVI 的音频、触摸、帧调度；同车端到端对照 | 研究离线；对照需实车 | 已有第一轮调研 | 输出可落地的对照结论 |

## 4. 推荐迭代顺序

1. **P0 离线日志分析**：先量化现有数据，避免再靠体感猜。
2. **P1 音频低延迟实验档**：最大已知延迟，离线可写完并单测；一次短车测即可判断。
3. **P2 视频自适应缓冲**：减少深缓冲的延迟代价；离线实现与仿真。
4. **P3 触摸**：按用户要求延后，但可先离线加打点和 `TCP_NODELAY`。
5. **P4 原方控**：等一次短车按键验证后再决定桥接。
6. **P5 系统/网络**：与 P1/P2 的车测合并，不单独占车。

## 5. 最小车测清单（一次控制在 5–10 分钟）

车停稳、车机通电：

1. 安装当前试验 APK；确认版本。
2. 投屏前台，记录默认/当前档 1–2 分钟。
3. 切「顺滑+」「低延迟」「最低延迟」各一轮：每次断开重连，前台 30–60 秒；打开音频 A/B（若该版本有）。
4. 如果有原方控测试：按播放/暂停、上一首、下一首、语音；抓一次 logcat。
5. 结束前拉 `/data/data/io.github.gcbond.openhc/files/diagnostics/log.txt`。
6. 有条件时用 240 fps 慢动作录一次“触摸→画面变化”，用来量真正端到端。

## 6. 指标与验收

- **视频**：输入/解码/上屏 fps、解码平均与 p50/p90、积压、到达抖动、顺延/顶替/节拍多等；目标是在不明显增加延迟的情况下让上屏接近输入。
- **音频**：OpenHC 总延迟（队列+音轨+硬件）、欠载次数、断音；目标先降到 200 ms 以内，再评估 150 ms。
- **触摸**：触摸发送延迟、触摸到下一帧延迟、端到端视频帧数（240 fps）；与 CarPlay 同条件对比。
- **系统**：loadavg、后台 CPU、WiFi RTT、扫描日志。
- **原方控**：按键码/广播是否到达、是否被 OpenHC 收到。

## 7. 离线资源

- 日志：`openhc-诊断日志-20261221-2100.txt`
- CarPlay 调研与原方控初查：`OpenHC-CarPlay参考与原方控初查-20261221.md`
- 实车检查：`OpenHC-实车检查-20261221-1840.md`
- 持续追加的诊断与版本记录：`OpenHC-银河L6-诊断与fork计划.md`
- 参考：DiPlay 的 `SMOOTH_WIRELESS.md`、`FramePacer.kt`、`TouchLatencyProbe.kt`；LIVI 的 `codec.rs`、`fanout.rs`。

## 8. 为什么看起来 DiPlay 更顺（作为参考）

- **DiPlay 显示的 CarPlay 画面来自 iPhone**：iPhone 侧渲染和 CarPlay 帧时间戳本身较稳定；DiPlay 自己主要负责硬件解码和送显，不是它重画了 CarPlay UI。
- DiPlay 有可选的 **Smooth video**：用源帧时间戳映射到车机时钟，再加 30–200 ms 自适应显示延迟，吸收 iPhone/解码器的攒帧。它默认关闭，文档明确说会增加触摸延迟；其测试车默认模式约 42 fps，开 Smooth 后约 50 fps。
- DiPlay 的输出也是 MediaCodec → SurfaceView；它另外对触摸有 `TouchLatencyProbe`，并支持 Geely 方控键桥接。
- DiPlay 的设置页大量使用 Android 原生 View（设置控件是 LinearLayout/TextView/RadioButton 等），不是把整个 CarPlay 画面做成应用内复杂动画；其菜单流畅不等于 CarPlay 投影的帧调度天然更好。
- 因此“DiPlay 操作界面很流畅”要分两种：如果是 **DiPlay 自己的设置界面**，它只是原生 Android UI；如果是 **投出来的 CarPlay 画面**，主要来自 iPhone 的渲染/帧时间戳，加上 DiPlay 可选的平滑调度。OpenHC 能借鉴的是后者；无法照搬 iPhone 源端和 AirPlay HID/事件通道输入协议。

## 9. CarPlay 输入路径与 HiCar 的区别（2026-12-21 补）

- DiPlay 的 CarPlay 触摸不是普通 USB/蓝牙 HID：`AirPlaySession.sendTouch()` 把触摸点编码成 HID 报告，经 **AirPlay 加密事件 TCP 通道**（`sendHidReport`/`hidSendReport`）发给 iPhone。
- 它在打开这个事件连接时特意设置了 **TCP_NODELAY**，注释写明是为了避免小 HID/事件写被 Nagle 合并；触摸 HID 报告是 2 个触点、每个 6 字节级别的数据。
- HiCar 对应的是 **UIBC 触摸报告**，走单独的 remote-control TCP 连接；OpenHC 的 `SocketRunner` 目前没有给 TCP socket 设 `TCP_NODELAY`，`sendInput` 也先投到协议线程再发。
- 所以协议不能直接照搬：Honor/HiCar 手机不会接受 CarPlay/AirPlay HID；但工程手法可以借：
  1. 给 HiCar 的交互 TCP 连接设 `TCP_NODELAY`；
  2. 输入任务在协议线程中优先/单独处理，别排在普通控制工作后面；
  3. 按最新触点状态发报告，避免攒包；
  4. 加触摸发送→下一帧的探针，并最终用 240 fps 相机量端到端。
- iPhone 输入是否真的比 HiCar 更快，目前没有同车实测，不能凭“CarPlay 更顺”断定是输入协议的优势；视频源端/帧时间戳和 iPhone UI 渲染也占很大因素。P3 会先量再判断。

## 10. 执行进展（2026-12-21 22:35）

- **P0 已完成**：离线分析 1.2MB 日志，结论见 `OpenHC-P0-离线分析-20261221.md`。确认音频约 274–345ms 是当前最大的已知软件延迟；解码和 WiFi 不是主瓶颈；视频源帧抖动仍在。
- **P1 已做 A/B 实验档**：427 新增默认关闭的「投屏音乐低延迟（实验）」；媒体音频起播 150ms、音轨 80ms、申请低延迟输出。未改默认、未推广；等一次短车测确认是否有确定收益。
- 未做 P2/P3/P4：在没有测量确认前不加自适应视频缓冲、触摸默认变化或方控桥接，遵守“没有确定收益不要做”。


## 11. 代码准备完毕（2026-12-21 23:40）

- P1：427 音频低延迟实验档（默认关）。
- P2：428 新增「源时间戳平滑（实验）」视频档（默认不选）；`SourceTimestampPacer` 有单元测试。
- P3：429 给 TCP socket 加 `TCP_NODELAY`；无线/有线/中转触摸入口打点，`OpenHC-Touch` 每 100 个样本输出 p50/p90/max。输入队列优先级暂未改（先看打点数据）。
- P4：仅加「未识别窗口按键」诊断日志（`OpenHC-Keys`），不做 Flyme keyserver 桥接；需实车按键确认。
- P5：系统/后台/有线对照只写进统一测试计划。
- 统一测试计划：`OpenHC-429-实车测试计划-20261221.md`；429 APK 包含上述全部代码，可一次停车完成核心测试。


## 12. 第一次 429 实车结果（2026-12-22）

- 源时间戳平滑：输入/上屏约 47.8/41.3（86%），低于顺滑+；回退 0，问题在调度丢帧；暂不推广，需重新设计。
- 音频低延迟：总延迟 282ms（旧档约 337ms），但欠载最高 5 次（旧档 1）；方向有效但不稳，默认保持关。
- 触摸 app 内 p50 6ms/p90 17ms/max 138ms；完整端到端仍需相机。
- 方控标准媒体键（下一首/上一首/暂停）已通过车机媒体会话转发；语音键未看到事件，暂不桥接。


## 13. 长导航实车结果（2026-12-22 07:06–07:47）

- 音乐卡顿：媒体总延迟平均 391.5ms，欠载最大 10 次，缓冲放空 11 次；期间 RTP 序号跳变 9 次；车机 loadavg 22–25，导航/语音/EVCC 占 CPU。薄的音频低延迟档在导航下不稳，建议关闭。
- 媒体键失效：07:03:51 音乐暂停后媒体焦点释放，OpenHC 明确关闭媒体按钮会话；直到 07:06:54 音乐恢复才重建。当前 `dumpsys media_session` 中 OpenHC 无活动会话。
- 待确认：用户说的“媒体音量键”是媒体播放键还是音量加减键。前者可通过保持 MediaSession 实验修复；后者当前 MediaSession 收不到，需要 Flyme keyserver/系统输入路径。


## 14. 方控与 EVCC 媒体桥（2026-12-22 09:30）

- 用户明确说的是车机方向盘媒体键（不是音量键）：没放音乐时无法用方控启动手机音乐。
- 根因确认：OpenHC `MediaKeySession` 只在媒体焦点持有时建立；暂停音乐后关闭。EVCC 日志显示它桥接 `io.github.gcbond.openhc` 的 MediaSession 到 `ecarx.xsf.mediacenter`，OpenHC 会话消失时 EVCC 冻结为 paused。
- 430 新增默认关闭的「不播放音乐也保留媒体键（实验）」开关，只在按键就绪期间保留 OpenHC 的 MediaSession；不改媒体焦点，不处理音量键。
- 430 测试计划见 `OpenHC-430-方控常驻测试-20261222.md`。若关闭 EVCC 媒体桥后 OpenHC 仍收不到车机按键，下一步需要 OpenHC 自己实现车机媒体中心（EAS/IMediaCenterSvc）桥接。


## 15. 方控依赖 EVCC 媒体桥已确认（2026-12-22 09:30）

- 安装 430 且 `keep_session=true` 后，关闭 EVCC 媒体桥/服务：OpenHC 的 MediaSession 仍在（`dumpsys media_session` 显示 `io.github.gcbond.openhc` active=true、state=PLAYING），但车机方向盘媒体键没有任何事件到 OpenHC。
- 结论：车机物理方控不经过标准 Android MediaSession；EVCC 的 MCBridge 是车机媒体中心（`ecarx.xsf.mediacenter`）的桥。430 能解决“有 EVCC 桥时没音乐也需要会话”，但完全去掉 EVCC 必须让 OpenHC 自己成为车机媒体源。
- 车机系统里有 `EcarxAutoOpenAPI.apk`（EAS 框架），包含 `MediaCenterAPI`、`MusicClient`、`IMusicClient` 的 `onPlay/onPause/onNext/onPrevious` 等回调；系统 QQ 音乐也使用这套 SDK 注册媒体源。这是 OpenHC 脱离 EVCC 的正确技术入口。
- 下一步候选：做 OpenHC 自己的 EAS MusicClient 最小 PoC，注册成车机媒体源，在关闭 EVCC 时验证方控；需要引入车机 EAS SDK并实车测试，工作量明显大于 430。


## 16. 脱离 EVCC 的原生 EAS 媒体源（2026-12-22 09:45）

- 确认 EVCC 关闭后，即使 OpenHC 的 MediaSession 仍 active=PLAYING，车机物理方控也没有事件到 OpenHC。
- 431 引入车机 EAS SDK，新增默认关闭的「OpenHC 自己接车机媒体源（实验）」：
  - `MediaCenterAPI.registerMusic` 注册 `OpenHC` 为音乐源；
  - `onPlay/onPause/onNext/onPrevious` 转到 `MediaKeys` 回控；
  - 测试说明见 `OpenHC-431-原生EAS媒体源-测试说明.md`。
- 已知风险：EAS 媒体中心权限是 signature|privileged，普通安装可能拿不到；若实车 `OpenHC-Eas` 日志报未就绪/注册失败，需要 root/权限或另找 keyserver 路线。431 尚未上车验证。
