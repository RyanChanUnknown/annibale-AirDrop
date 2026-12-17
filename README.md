# annibale-AirDrop

REDMI K90（`annibale`）原生小米互传 AirDrop 移植。KernelSU 模块提供 5 GHz STA + AWDL 共存后端与严格的开机校验；LSPosed 模块提供 K90 兼容钩子，并已把必需的 MiAirDrop 5GHz 模块合并进同一个 APK。保留原 APK，不修改或重新签名小米互传。

当前版本：**KernelSU 模块 v0.4.5-coex-4.0.7-keepawake（versionCode 17）/ LSPosed 合并模块 v0.4.8-merged（versionCode 12）**。

## 给普通用户：照着做就能装好

适用：REDMI K90，系统 **OS4.0.7.0.XPKCNXM**，小米互传 5.5.1_20261126_2148。手机需要已经用 KernelSU / SukiSU 获取 root，并装好 LSPosed 2.2.2 与 Zygisk Next 880。如果这些条件不满足，请先不要安装。

### 第 1 步：下载模块

打开本仓库的 [Releases](../../releases)，在最新版本里下载：

- `annibale-AirDrop-KernelSU-v0.4.5-coex-4.0.7-keepawake.zip` —— 要刷入的模块

固件相关的工具在第 2 步按所选方法再下载：`annibale-AirDrop-firmware-fetcher.apk`（App，推荐）或 `annibale-AirDrop-firmware-tools.zip`（电脑 / Termux 用）。同页的 `K90-AirDrop-merged-v0.4.8.apk` 已经包含在模块 ZIP 里，普通安装不用单独下载。

### 第 2 步：把固件送到手机（下面三种方法选一种，推荐方法 A）

**方法 A：安装「K90 固件获取」App（最简单，推荐）**

1. 从 Releases 下载 `annibale-AirDrop-firmware-fetcher.apk`，在手机上安装并打开。
2. 点“开始获取固件”，等它显示“已保存到 Download/s24u-amss20.bin”。只需要手机和网络，不需要电脑，也不需要 root。
3. 然后直接做第 3 步刷模块。

**方法 B：用电脑**

1. 电脑装好 Python 3.8 或更高版本；要自动把固件推送到手机时，还需要 ADB（Android platform-tools）。手机打开“USB 调试”并连上电脑。
2. 解压 `annibale-AirDrop-firmware-tools.zip`，在解压出来的文件夹里打开 PowerShell，运行：

   ```powershell
   python firmware/get_amss20.py --push
   ```

   脚本会从三星官方服务器下载并校验固件，然后自动放到手机的 `/sdcard/Download/s24u-amss20.bin`。
3. 如果电脑上已经有匹配的固件文件，可以运行：

   ```powershell
   python firmware/get_amss20.py --file "D:\path\to\ezif.bin" --push
   ```

   或者去掉 `--push` 运行，生成 `s24u-amss20.bin` 后自己复制到手机的 Download 文件夹。

**方法 C：手机 + Termux**

1. 在手机上安装 Termux（建议从 F-Droid 安装）。打开后运行：

   ```sh
   pkg install python
   termux-setup-storage
   ```

   首次运行 `termux-setup-storage` 时，按提示允许 Termux 访问文件。
2. 用手机浏览器从 Releases 下载 `annibale-AirDrop-firmware-tools.zip`（默认在 Download 文件夹）。
3. 回到 Termux 运行：

   ```sh
   cd /sdcard/Download
   python -m zipfile -e annibale-AirDrop-firmware-tools.zip fw
   sh fw/firmware/termux-get-firmware.sh
   ```

   脚本会在手机上直接下载并校验固件。看到“完成：/sdcard/Download/s24u-amss20.bin”后，直接继续第 3 步刷模块即可。

### 第 3 步：刷入模块

1. 手机上先退出 Apple 互传页面，并关闭接收。
2. 打开 KernelSU / SukiSU 管理器 → 模块 → 安装，选择 `annibale-AirDrop-KernelSU-v0.4.5-coex-4.0.7-keepawake.zip`。
3. 安装完成后重启手机。
4. 如果以前装过独立的 MiAirDrop 模块（`io.github.wxxsfxyzm.miairdrop.coex`），请在 KernelSU 里卸载它。合并后的 APK 已经包含它的功能。

### 第 4 步：在 LSPosed 里启用

1. 打开 LSPosed → 模块，打开 **K90 AirDrop** 的开关。
2. 作用域勾选：**小米互传**、`com.android.bluetooth`、`com.xiaomi.bluetooth`。
3. 再重启一次手机。

### 怎么用

- **发文件**：在相册或文件管理里点“分享”，选择 Apple 设备（会和小米设备显示在同一行）。
- **收文件**：下拉控制中心，点“接收 Apple 文件”磁贴；接收开关也可以在 KernelSU 的模块操作里切换。
- **注意**：模块运行期间手机不会休眠（为了避开息屏时 Wi-Fi 固件崩溃的问题），耗电会增加。
- 只支持上面写的机型、系统和小米互传版本；版本不匹配时安装会被拒绝。

更详细的说明见 [4.0.7 适配说明](docs/ADAPTER-4.0.7.md)、[合并模块说明](docs/LSPOSED-MODULE.md)、[使用说明](docs/USAGE.zh-CN.txt)。

## 使用方式（技术版）

- 从文件管理、相册等应用选择“分享至 Apple 设备”，原生会话自动启动无线后端；系统分享面板里 Apple 设备与小米设备同列，可直接点击发送。
- 控制中心“接收 Apple 文件”磁贴打开原生接收页面。
- “所有人”接收模式不再 10 分钟自动关闭；接收开关可反复开关，由 watcher 拉起 MiShareService 并可关闭，无需重启。
- 5 GHz STA + AWDL 共存：空闲桥接驻留时普通 Wi-Fi 可用；AirDrop 会话期间保留 5 GHz STA 与 AWDL 所需的 Wi-Fi 状态。
- 模块运行期间持有内核唤醒锁 `k90_airdrop`（设备不休眠），用于规避息屏休眠时 WLAN 固件的 MHI RDDM 崩溃。这是临时规避，不是固件修复，耗电会增加。
- 安装与每次开机均严格检查硬件、系统、内核、驱动、框架版本和文件哈希；不匹配即拒绝安装或停用模块。

## 已验证组合

| 项目 | 版本 |
|---|---|
| 设备 | REDMI K90 / annibale / 2510DRK44C |
| SoC / 无线 PCI | QTI SM8750 / sun / 17cb:1107 |
| 系统 | OS4.0.7.0.XPKCNXM，Android 17 / SDK 37 |
| 内核编译身份 | 6.6.118-android15-8-g0908354dac1b-ab16143355-4k，另核验完整哈希 |
| 小米互传 | 5.5.1_20261126_2148（verify.sh 同时接受 5.5.0_20261029_1004，均为固定 APK 哈希） |
| SukiSU / ksud | 4.3.0-r2，uapi 6 |
| LSPosed | 2.2.2 / 7954（API 102，verify.sh 同时接受 2.2.1 / 7931） |
| Zygisk Next | 1.5.3 / 880 |
| SELinux | Enforcing |

完整约束见 [使用说明](docs/USAGE.zh-CN.txt) 和 [verify.sh](module/verify.sh)。其他系统、内核和机型尚未覆盖，检查失败时应重新适配。

## 固件获取 App（手机端）

「K90 固件获取」是一个独立的 Android 小应用（包名 `org.annibale.firmware`，Android 13 及以上）：只在手机上从三星官方 FUS 服务器读取约 5 MiB 数据，在本地解密还原并校验 SHA-256，然后保存到 `Download/s24u-amss20.bin`。

- 应用内只带偏移配方（`assets/recipe.json`），不包含固件字节；只申请网络权限，不需要 root。
- 下载 Releases 里的 `annibale-AirDrop-firmware-fetcher.apk`，打开后点“开始获取固件”即可。
- 源码与构建说明：[tools/firmware-fetcher/README.md](tools/firmware-fetcher/README.md)。
- 不用 App 时，也可以用同页的 `annibale-AirDrop-firmware-tools.zip` 在电脑或 Termux 上获取固件，说明见 [firmware/README.md](firmware/README.md)。

## 下载与安装（手动 / 开发）

[Releases](../../releases) 提供：

- `annibale-AirDrop-KernelSU-v0.4.5-coex-4.0.7-keepawake.zip`：可直接交给 KernelSU / SukiSU 安装的模块，已集成合并 LSPosed APK，**不含外部固件**。
- `K90-AirDrop-merged-v0.4.8.apk`：合并后的 LSPosed 模块（K90 AirDrop + MiAirDrop 5GHz），独立 APK 用于更新或开发，需要模块后端配合。
- `annibale-AirDrop-firmware-tools.zip`：固件获取工具（电脑 / Termux 用，不包含固件本身）。
- `annibale-AirDrop-firmware-fetcher.apk`：「K90 固件获取」App（只在手机上从三星官方获取固件；不包含固件）。

SHA-256 见 [SHA256SUMS.txt](SHA256SUMS.txt)。外部固件不在仓库和 Release 中分发；公开 ZIP 安装时会从已有安装或 `/sdcard/Download` 导入已校验的 S24 Ultra EZIF 固件（固定 SHA-256 `37d409044902fb5e4eb47aff5c543adb0dfd6a56e4e38ff723feb823bc8b522f`）。

安装步骤：

1. 若模块当前正在运行，先关闭接收、在 KernelSU / SukiSU 管理器禁用当前模块并重启回原厂 WLAN。
2. 安装公开 ZIP（自动导入固件并安装合并 APK）；或手动 `adb install -r --user 0 K90-AirDrop-merged-v0.4.8.apk`。
3. 如仍装有独立 MiAirDrop 模块，请卸载，避免同一 MiShare 进程里出现两份 `CoexModule`：

   ```powershell
   adb shell pm uninstall --user 0 io.github.wxxsfxyzm.miairdrop.coex
   ```

4. 重启，在 LSPosed 启用 **K90 AirDrop**，作用域勾选“小米互传”（`com.miui.mishare.connectivity`）、`com.android.bluetooth`、`com.xiaomi.bluetooth`。无需单独给 APK 授予 root，不支持 TWRP / Recovery 安装。
5. 解锁后等待 watcher 启动（日志 `foreground service started with LSPosed hooks`），在 KernelSU 模块操作里打开接收（或点系统磁贴打开接收页）。

合并方式、作用域、日志检查与回退见 [LSPosed 合并模块说明](docs/LSPOSED-MODULE.md)；OS 4.0.7 的校验变化、验证记录与限制见 [4.0.7 适配说明](docs/ADAPTER-4.0.7.md)。固件细节见 [固件说明](firmware/README.md) 与 [固件授权说明](docs/FIRMWARE-LICENSING.md)。

## 源码结构

| 目录 | 内容 |
|---|---|
| `app/` | 合并 LSPosed 模块源码（libxposed API 102）：K90 兼容钩子 + 内置 MiAirDrop 5GHz 入口（`META-INF/xposed/*`）。构建见 [app/BUILDING.md](app/BUILDING.md)。v0.3.6 的旧版 app 构建脚本、stubs 与 assets/xposed_init 已移除。 |
| `module/` | KernelSU 校验、开机启动、监督进程、watcher（含常驻唤醒锁）、共存后端脚本与开放运行载荷 |
| `driver/k90-wlan/` | MiCode annibale 基线合入当前移植补丁的完整 WLAN 源码 |
| `driver/k90-wlan-current.patch` | 相对固定 MiCode 基线的移植补丁 |
| `driver/houji-support/` | 固定 Houji 版本的桥接、Wonder 和所需头文件 |
| `driver/build-reference/` | K90 配置、符号、原构建布局参考脚本与 ABI 校验工具 |
| `upstream/houji/native/` | 固定 Houji 版本的 owly、Android runner 和 wonder-init 源码 |
| `runtime-reference/` | 当前 XosBridge 参考源码 |
| `docs/` | 构建、适配及验证说明 |
| `firmware/` | 官方服务器获取工具及仅含位置参数的固件索引 |

参见 [构建说明](docs/BUILDING.md)、[验证记录](docs/VALIDATION.md)、[上游固定版本](upstream-lock.json)。相同无线载荷此前已通过 131 B 和 16 MiB 双向回传及哈希核对；尚未做长期内存压力测试。

## 已知限制

- **模块运行期间设备保持唤醒**：唤醒锁是规避 WLAN 固件崩溃的临时方案，不是固件修复，耗电会增加。
- 4.0.7 适配已完成启动、WLAN/驱动加载、AWDL 会话与 LSPosed hooks 验证；这轮没有用 iPhone 实际传文件，也没有重跑 12.5 分钟灭屏 soak。
- 仅适配固定机型 / 系统 / 小米互传版本；混淆类名或版本变化需要重新适配。
- 合并 APK 与独立 MiAirDrop 模块互斥，不要同时启用。
- 合并 APK、KernelSU 模块与 `module/companion/Annibale-XOS-Compat.apk` 需配套更新，`files.sha256` 随包重算。

## 历史版本（已归档）

- **v0.3.5 / v0.3.6（无线独占后端）**：AirDrop 传输期间普通 Wi-Fi 会断开，不支持与 Wi-Fi 共存，仅适配 OS4.0.5 等旧组合。已由当前支持 5 GHz STA + AWDL 共存的版本取代。归档源码在分支 `archive/v0.3.x-exclusive-wifi`，旧 Release 已转为草稿、不在公开 Releases 列表显示；固件获取工具已随当前版本发布。详见 [docs/ARCHIVE.md](docs/ARCHIVE.md)。

## 移植建议

[移植记录与建议](docs/PORTING.md) 记录了 Binder/SELinux 文件描述符、flock 继承、ABI 对齐、分享会话生命周期、未导出接收页和重复发现的 mDNS 出站网卡问题，并区分实测结论与后续建议。继续移植时，优先保证失败恢复，再扩展机型、共存和省电功能。

## 上游与授权

感谢 [ha0xin/houji-airdrop](https://github.com/ha0xin/houji-airdrop)、[AdenXie/pandora-airdrop](https://github.com/AdenXie/pandora-airdrop)、[wxxsfxyzm/MiAirDrop](https://github.com/wxxsfxyzm/MiAirDrop)、[MiCode](https://github.com/MiCode) 及 [t4t5/owly](https://github.com/t4t5/owly) 的实现与源码。

新增兼容及打包代码沿用 GPL-2.0-only；已有文件的版权与许可证声明优先。合并 APK 内嵌的 MiAirDrop DEX 与 `libdexkit.so` 来自未修改的上游（GPL-3.0）。各组件边界及保留的许可证见 [NOTICE.md](NOTICE.md) 和 [LICENSES](LICENSES)。
