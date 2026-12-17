# K90 AirDrop OS4.0.7.0 适配说明

日期：2026-12-17  
适用：REDMI K90 `annibale` / OS4.0.7.0.XPKCNXM / 小米互传 5.5.1_20261126_2148

- KernelSU 模块：`0.4.5-coex-4.0.7-keepawake`（versionCode 17）
- LSPosed 合并模块：`0.4.8-merged`（`K90-AirDrop-merged-v0.4.8.apk`，versionCode 12）

## Release 文件

| 文件 | 说明 |
|---|---|
| `K90-AirDrop-merged-v0.4.8.apk` | 合并后的 LSPosed 模块（K90 AirDrop + MiAirDrop 5GHz），本版未修改，仍适用 |
| `annibale-AirDrop-KernelSU-v0.4.5-coex-4.0.7-keepawake.zip` | 适配 OS4.0.7.0 的 KernelSU 模块（公开版，**不含固件**），内含合并后的 LSPosed APK；version `0.4.5-coex-4.0.7-keepawake`，versionCode 17 |

含固件的 `*-with-firmware.zip` 仅限本机使用，不公开分发。公开 ZIP 安装时会按 `module/import-firmware.sh` 的顺序导入已校验的 S24 Ultra EZIF 固件（SHA-256 `37d409044902fb5e4eb47aff5c543adb0dfd6a56e4e38ff723feb823bc8b522f`）：

1. 已安装模块的 `payload/firmware/ezif.bin`
2. `/data/adb/annibale-xos/firmware/ezif.bin`
3. `/sdcard/Download/s24u-amss20.bin` 或 `/sdcard/Download/ezif.bin`

SHA-256：

```text
cc4e65d2c68232783dddd748908f95fedae5064c62d233e7dfdca17a07b04c52  K90-AirDrop-merged-v0.4.8.apk
9662226ed6681c1792fa19441df7887edf10b24ef46dbb0862053b3530a45b4b  annibale-AirDrop-KernelSU-v0.4.5-coex-4.0.7-keepawake.zip
```

## OS 4.0.7 适配内容

内核身份、WLAN 固件和 MiShare APK 均未变化，改变的是系统版本/指纹与 stock WLAN 驱动：

- 版本/指纹检查改为 `OS4.0.7.0.XPKCNXM` / `OS4.0.7.0.XPKCN` / `Redmi/annibale/annibale:17/CP2A.260605.016/OS4.0.7.0.XPKCNXM:user/release-keys`。
- 新 stock WLAN 驱动 SHA-256：`0da71e2b38336c65a7a6f6ff1908b2c962d0269d245d24ec5c11d9d14d31ae81`
- 新 stock WLAN 驱动 build-id SHA-256：`888c75e40ce8bb3dd2d118b6e90faf8061960e38b6aa0f1a32c39cd8355aa10b`
- `verify.sh`、`early-guard.sh`、`backend-action.sh`、`payload/radio.sh` 的版本/指纹/hash 校验已同步；`payload/installation.sha256` 已重算。
- KernelSU 模块版本更新为 `0.4.5-coex-4.0.7-keepawake`（versionCode 17）。
- 其它内容保持：内核版本 `6.6.118-android15-8-g0908354dac1b-ab16143355-4k`、`amss20.bin`、MiShare 5.5.1 APK、LSPosed 2.2.2、Zygisk Next 880、ksud 4.3.0-r2 均未变化。
- 常驻唤醒锁补丁继续生效：`receive-watch.sh` 在整个 watcher 生命周期持有 `k90_airdrop`，模块运行期间设备不休眠。
- `companion/Annibale-XOS-Compat.apk` 为合并 APK；LSPosed 作用域三个包。

## 手机端验证（OS4.0.7）

用含固件的本地模块通过 `ksud module install` 安装并重启后：

- 安装器校验 `COMPATIBILITY_PASS`，开机 `EARLY_BOOT_PASS`、`COMPATIBILITY_PASS`。
- 模块未再被禁用，Wi-Fi 连接 `Xiaomi_6613_5G`（5 GHz，5180 MHz）。
- watcher 日志：`wakelock HELD`、`foreground service started with LSPosed hooks (attempt=1)`。
- 开启接收后：`MiAirDropCoex: AirDrop receiving on (everyone)`、`5GHz STA kept for AWDL (5180 MHz reported as 2412)`、`AnnibaleXosCompat: MDNS_XOS_OUTBOUND_INTERFACE_FIXED hop=255`，AWDL `START_OK`，PT `published=1 phase=3`。
- 无相关崩溃；当前接收开关为 2（开启）。

这轮没有用 iPhone 实际传文件，也没有重跑先前那 12.5 分钟灭屏 soak；已完成启动、WLAN/驱动加载、AWDL 会话和 LSPosed hooks 验证。

## 安装 / 回退

- 先为本机准备已校验的 EZIF 固件（见上），再用 KernelSU 的模块安装器刷入公开 ZIP；它会自动安装合并后的 LSPosed APK。若模块当前正在运行，按原项目要求先关闭接收、禁用当前模块并重启回原厂 WLAN 再刷入。
- 如仍装有独立的 `io.github.wxxsfxyzm.miairdrop.coex`，请在重启前卸载，避免同一进程里出现两份 `CoexModule`。
- 如果以后要回到 OS 4.0.5 的适配，需要使用对应的 4.0.5 包，不能混用本次的 4.0.7 校验常量。
- 回退 APK：覆盖安装旧版 `org.annibale.xoscompat` APK（versionCode 更低时用 `adb install -r -d`），并按 `docs/LSPOSED-MODULE.md` 的说明恢复两个独立 LSPosed 模块。
