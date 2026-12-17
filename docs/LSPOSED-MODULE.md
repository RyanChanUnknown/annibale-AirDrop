# K90 AirDrop 合并 LSPosed 模块（v0.4.8-merged）

> 本文记录合并 APK 的构建与验证（2026-12-17，在 OS4.0.5.0.XPKCNXM 上完成）。OS4.0.7.0.XPKCNXM 的适配、版本校验与唤醒锁改动见 [ADAPTER-4.0.7.md](ADAPTER-4.0.7.md)。

把原先两个必需的 LSPosed APK 合并为一个 APK：

- `org.annibale.xoscompat` v0.4.7（K90 AirDrop）
- `io.github.wxxsfxyzm.miairdrop.coex` v1.1.0 / 2026.12.06.1（MiAirDrop 5GHz）

合并后的 APK 文件名：`K90-AirDrop-merged-v0.4.8.apk`

- 包名：`org.annibale.xoscompat`
- versionName：`0.4.8-merged`，versionCode：`12`
- 签名证书 SHA-256：`6feaa3601bf5a28893dcd105450ff486290d333492350df4d7e800cbf34fb6fb`（与旧版 `org.annibale.xoscompat` 相同）
- APK SHA-256：`cc4e65d2c68232783dddd748908f95fedae5064c62d233e7dfdca17a07b04c52`

## 合并方式

采用现代 LSPosed 模块格式（`META-INF/xposed/*`，API 102），一个 APK 里放两个入口类：

```text
META-INF/xposed/java_init.list
  org.annibale.xoscompat.Hook
  io.github.wxxsfxyzm.miairdrop.coex.CoexModule
```

- `org.annibale.xoscompat.Hook`：原 K90 兼容钩子（BLE 扫描、`s1.b` AutoClose 拦截、分享菜单 AirDrop、`Activity.startActivity` 接收快捷方式、mDNS、Wi-Fi 状态/广播）从旧的 `de.robv.android.xposed` API 重写为 libxposed API 102。`ControlActivity`、`AirDropTile` 原样保留。
- `io.github.wxxsfxyzm.miairdrop.coex.CoexModule`：直接使用 MiAirDrop 2026.12.06.1 编译出的原 `classes.dex`（82,428 字节），未改逻辑；包含 MiAirDrop 的接收开关、接收页和 5GHz STA 逻辑（部分辅助类被 R8 内联），并携带 DexKit 原生库 `libdexkit.so`。
- 作用域（`scope.list`）：`com.miui.mishare.connectivity`、`com.android.bluetooth`、`com.xiaomi.bluetooth`。
- 不再包含 legacy `assets/xposed_init` 或 manifest 中的 xposed meta-data。
- GPL 许可证文本打包在 `META-INF/licenses/`。

## 安装/启用步骤

1. 安装合并 APK（同签名覆盖升级即可）：

   ```powershell
   adb install -r --user 0 K90-AirDrop-merged-v0.4.8.apk
   ```

   或运行仓库里的 `scripts/install-merged.ps1`（需要手机已连接且已授权 ADB）。

2. 卸载原来的独立 MiAirDrop 模块 APK，避免同一个 MiShare 进程里出现两份 `CoexModule`：

   ```powershell
   adb shell pm uninstall --user 0 io.github.wxxsfxyzm.miairdrop.coex
   ```

3. 重启手机。

4. 打开 LSPosed 管理器 → 模块 → **K90 AirDrop**，确认启用，作用域勾选：

   - 小米互传（`com.miui.mishare.connectivity`）
   - `com.android.bluetooth`
   - `com.xiaomi.bluetooth`

   这台手机上此前已为 `org.annibale.xoscompat` 写入了启用状态和这三个作用域，升级后通常保留。

5. 解锁后等待 watcher 启动，检查：

   ```powershell
   adb shell "su -c 'cat /data/adb/annibale-xos/state/receive-watch.log'"
   adb shell "logcat -d -s AnnibaleXosCompat:V | grep -E 'HOOK_ACTIVE|BLE_SHARE|KEEP_EVERYONE|MDNS'"
   adb shell "logcat -d | grep -E 'MiAirDropCoex|MiAirDrop'"
   ```

   期望看到：
   - `foreground service started with LSPosed hooks (attempt=1)`
   - `AnnibaleXosCompat: HOOK_ACTIVE version=0.4.8-merged`
   - `MiAirDropCoex: installed receive switch hooks=...`
   - Bluetooth 进程里 `BT_SCAN_HOOK_ACTIVE package=com.xiaomi.bluetooth`

## 当前验证状态（2026-12-17 实测）

PC 端：

- `aapt2` 编译资源、编译 DEX、打包
- `zipalign -c -p 4` 通过
- `apksigner verify` 通过（v3 签名，证书与旧版一致）
- 包名、版本、入口列表、作用域列表检查通过
- 两个 dex 的内容与 `libdexkit.so` 已放入 APK

手机端（REDMI K90，OS4.0.5.0.XPKCNXM，小米互传 5.5.1_20261126_2148）：

- 已覆盖安装 `org.annibale.xoscompat` 0.4.8-merged（versionCode 12），并卸载独立 MiAirDrop APK（当前只剩合并后的一个 APK）。
- **注意：第一次安装后立即重启时，系统曾以 `Failed to parse .../base.apk` 删除过一次应用。重新安装并做完整重启后应用保留，启动日志里没有再出现该包的解析失败或 `Deleting invalid package` 记录；原因未定位，之后未复现。**
- 完整重启后，LSPosed 状态为 `Modules: 39 installed, 20 enabled user states`，K90 AirDrop 已启用、三个作用域生效。
- 日志确认两个入口都加载：
  - `AnnibaleXosCompat: HOOK_ACTIVE version=0.4.8-merged`
  - `KEEP_EVERYONE hooked s1.b.f()/i()/d()`、`SHARE_MENU_APPLE hooked ...`
  - `MiAirDropCoex: installed hook=...a.y0.a(WifiInfo)`
  - `MiAirDropCoex: installed receive switch hooks=...`
  - `BT_SCAN_HOOK_ACTIVE` 在 `com.android.bluetooth` 和 `com.xiaomi.bluetooth` 两个进程都出现
  - watcher 日志：`foreground service started with LSPosed hooks (attempt=1)`
  - KernelSU boot guard：`COMPATIBILITY_PASS`
- 功能验证：
  - 打开接收（`mishare_switch_status=2`）：watcher 启动背景 discover；`MiAirDropCoex: AirDrop receiving on (everyone)`；`5GHz STA kept for AWDL (5180 MHz reported as 2412)`；`AnnibaleXosCompat: MDNS_XOS_OUTBOUND_INTERFACE_FIXED hop=255`；supervisor `START_OK`，Wi-Fi 保持连接。
  - 关闭接收（`=1`）：watcher 停止 background discover；`MiAirDropCoex: AirDrop receiving off`；supervisor `STOP_OK`；无相关崩溃。
- 当前手机状态：接收开关为 2（开启），合并模块已加载，KernelSU 模块已应用常驻唤醒锁补丁；设备在模块运行期间保持唤醒。

## 回滚

如果合并版在手机上出现问题：

1. 用原包里的 `org.annibale.xoscompat-v0.4.7.apk` 覆盖（versionCode 更低，需要 `adb install -r -d`，或先卸载再安装）；
2. 重新安装 `io.github.wxxsfxyzm.miairdrop.coex-1.1.0.apk`；
3. 在 LSPosed 里重新确认两个模块的启用状态与作用域（K90 AirDrop：小米互传 + 两个蓝牙包；MiAirDrop：小米互传）；
4. 重启。

## 注意

- 本模块只适配 REDMI K90 `annibale`、小米互传 5.5.1_20261126_2148，依赖 LSPosed 2.2.2（API 102）、Zygisk Next 880、ksud 4.3.0-r2；KernelSU 模块当前的系统版本校验（OS4.0.7.0.XPKCNXM）见 [ADAPTER-4.0.7.md](ADAPTER-4.0.7.md)。
- **2026-12-17 16:06 现场问题（已定位）**：pstore 内核日志显示开机约 885 秒（15:46:06）时 WLAN 固件发生 MHI RDDM 崩溃并进入 RAMDUMP DOWNLOAD MODE，紧接着出现 `ieee80211 wonder: PM: failed to resume async: error -108`，随后 PT provider 变成 `published=0 phase=7 closing=1`、`wlan0` DOWN/NO-CARRIER。触发条件是 AirDrop/AWDL 开启时设备进入息屏休眠的 WLAN WoW/offload 路径；provider 失联和 Wi-Fi 掉线都是结果。该问题在合并 APK 安装前（15:10）也出现过一次。
- **临时修复（已应用到手机 KernelSU 模块）**：`receive-watch.sh` 在 watcher 整个生命周期持有内核唤醒锁 `k90_airdrop`，不再随接收开关释放；`supervisor.sh` 退出时强制释放。灭屏约 12.5 分钟、38 个采样点验证：Wi-Fi 持续连接、PT provider 保持 `published=1 phase=3 error=0 closing=0`、RDDM 计数 0。这是规避休眠触发条件的临时修复，不是修复 WLAN 固件；模块运行期间设备不会休眠，耗电会增加。补丁文件在 `kernel-module-wakelock-patch/`。
- 从 KernelSU 模块 `0.4.5-coex-4.0.7-keepawake` 起，`companion/Annibale-XOS-Compat.apk` 已是合并 APK（SHA-256 与 `K90-AirDrop-merged-v0.4.8.apk` 相同），`files.sha256` 已同步重算。
