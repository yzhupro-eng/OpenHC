# OpenHC 431 原生 EAS 媒体源测试

目标：关闭 EVCC 的媒体桥后，OpenHC 自己作为车机媒体中心的音乐源，接收方控播放/暂停/切歌。

## 431 做了什么

- 引入车机 EAS SDK 接口（`MediaCenterAPI`、`MusicClient`、`ecarx.xsf.mediacenter` AIDL）。
- 连接建立且「方向盘按键」中的新开关打开时，向车机 EAS 媒体中心注册 OpenHC 为音乐源。
- `onPlay/onPause/onNext/onPrevious` 回调转给 `MediaKeys`，再通过原来的回控连接发给手机。
- 新开关：设置 → 方向盘按键 → **「OpenHC 自己接车机媒体源（实验）」**，默认关闭。
- 这是 OpenHC 自己的源；需要把 **EVCC 的媒体桥接关闭**，否则两边会抢当前媒体源。

## 测试（车停稳，短测）

1. 安装 431。
2. 打开上述开关；保持 430 的「不播放音乐也保留媒体键」可按需，但本测试主要看 EAS。
3. 关闭 EVCC 的媒体桥/退出 EVCC；确认没有音乐，按方向盘播放键。
4. 看诊断日志 `OpenHC-Eas` 和 `OpenHC-Keys`：
   - 预期先出现 `EAS API 就绪：true`，再 `EAS 媒体源注册成功`；
   - 按播放键应出现 `收到播放控制命令 播放`、`来自车机 EAS 媒体源`，并转发给手机。
5. 如果出现 `EAS API 未就绪`、`EAS 注册失败`、`SecurityException` 或 Bind 失败：
   - 先看是否缺少 `ecarx.oem.permission.OPENAPI_MEDIACENTER_PERMISSION`（车机侧是 signature|privileged 权限，普通安装可能拿不到）；
   - 再检查 EAS/OpenAPI 凭据和系统媒体中心是否允许普通三方包注册。
   - 这种情况下 OpenHC 还没法脱离 EVCC，需要另找 root/权限路线或回到 EVCC 媒体桥。

## 注意

- 只处理播放/暂停/上一首/下一首；音量加减键不经过 EAS 方控这条路径。
- 原生 EAS 注册可能会要求车机把 OpenHC 当作当前播放源，可能影响车机收音机/其他音源；测试时先关闭 EVCC，最好停车。
- EAS SDK 源码来自车机系统和开源 carmedia 参考；详见工程内 `app/src/main/java/com/ecarx/EAS_SDK_PROVENANCE.md`。

## 权限核对（实车准备）

安装 431 后先看：

```text
adb shell dumpsys package io.github.gcbond.openhc | grep -i OPENAPI_MEDIACENTER
```

- 如果 `OPENAPI_MEDIACENTER_PERMISSION` 没有 `granted=true`，EAS 媒体中心很可能拒绝注册。
  该权限在车机是 `signature|privileged`；普通安装拿不到时，仅靠应用内代码无法绕过。
- 这时有两个方向：把 OpenHC 作为车机特权/系统应用安装（有风险，需要车主明确同意），
  或回到 EVCC 媒体桥作为方控来源。不要在没有备份和车主同意时改系统分区。
