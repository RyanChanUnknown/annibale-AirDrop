# 验证记录

## v0.4.5-coex-4.0.7-keepawake / LSPosed v0.4.8-merged：OS 4.0.7、合并模块与唤醒锁

验证日期：2026-12-17。适配 REDMI K90 / OS4.0.7.0.XPKCNXM / 小米互传 5.5.1_20261126_2148。

合并模块（OS4.0.5.0.XPKCNXM 上实测，4.0.7 沿用同一 APK）：

- `aapt2` 构建资源，编译 DEX，并用 MiAirDrop 1.1.0 原始 `classes.dex`（82,428 字节）与 `libdexkit.so` 打包；`zipalign -c -p 4`、`apksigner verify` 通过，v3 签名与旧版 `org.annibale.xoscompat` 相同。
- 手机覆盖安装 0.4.8-merged（versionCode 12）并卸载独立 MiAirDrop 后，LSPosed 日志确认两个入口加载：`HOOK_ACTIVE version=0.4.8-merged`、`KEEP_EVERYONE hooked s1.b.f()/i()/d()`、`SHARE_MENU_APPLE hooked ...`、`MiAirDropCoex: installed receive switch hooks=...`、两个蓝牙进程 `BT_SCAN_HOOK_ACTIVE`。
- 开启接收：`MiAirDropCoex: AirDrop receiving on (everyone)`、`5GHz STA kept for AWDL (5180 MHz reported as 2412)`、`MDNS_XOS_OUTBOUND_INTERFACE_FIXED hop=255`，Wi-Fi 保持连接；关闭接收后 watcher 停止 background discover，无相关崩溃。
- 首次安装后立即重启曾被系统以 `Failed to parse .../base.apk` 删除一次；重装并完整重启后未复现，原因未定位。

OS4.0.7 适配（用含固件的本地模块经 `ksud module install` 安装并重启）：

- 安装器 `COMPATIBILITY_PASS`，开机 `EARLY_BOOT_PASS`、`COMPATIBILITY_PASS`；模块未被禁用，Wi-Fi 连接 `Xiaomi_6613_5G`（5 GHz，5180 MHz）。
- watcher 日志 `wakelock HELD`、`foreground service started with LSPosed hooks (attempt=1)`；开启接收后 AWDL `START_OK`，PT `published=1 phase=3`，无相关崩溃。
- 本轮没有用 iPhone 实际传文件，也没有重跑 12.5 分钟灭屏 soak。

唤醒锁：

- 现场问题：AirDrop/AWDL 开启时息屏休眠，WLAN 固件发生 MHI RDDM 崩溃（pstore），随后 PT provider 失联、`wlan0` 掉线。
- 临时修复：`receive-watch.sh` 在 watcher 生命周期持有 `k90_airdrop`，`supervisor.sh` 退出时释放。灭屏约 12.5 分钟、38 个采样点验证 Wi-Fi 持续连接、PT `published=1 phase=3 error=0 closing=0`、RDDM 计数 0。属于规避，不是固件修复，会增加耗电。

以下为历史记录。

## v0.3.6：外部固件获取与安装

验证日期：2026-11-20。兼容 APK 仍为 v0.4.5，无线运行载荷不变。

- 从三星官方 FUS 读取固定 SM-S928B / FWD / S928BXXU6EZIF 包，按新索引实际下载 **5,293,504 字节（约 5.05 MiB）**，还原 **6,447,168 字节**的 amss20.bin。
- 回取结果 SHA-256 为 `37d409044902fb5e4eb47aff5c543adb0dfd6a56e4e38ff723feb823bc8b522f`，与此前实机验证的固件一致；ADB 推送和手机端哈希再次核对通过。
- 使用 `python -S` 禁用第三方 site-packages 后，内置纯 Python AES 路径再次从官方回取并还原到相同哈希；AES NIST 已知向量通过。本地错误固件、错误型号索引拒绝，正确缓存无需网络或索引文件。
- 位置索引的 1,015 个文件 extent 全部与本地既有固件逐段比较通过；公开索引只含版本、偏移、长度、布尔标记与哈希。
- 固件导入隔离测试六项通过：缺失、错误哈希、下载目录导入、旧安装复用、合法私有内置、损坏私有内置。损坏内置文件不会被外部文件悄悄替换，源文件保持不变。
- 公共 ZIP 在精确外部固件路径尚缺失时只通过安装预检，完整检查仍拒绝；静态文件篡改被拒绝，导入后完整清单通过。
- 新版兼容性检查的正常路径和十项拒绝条件通过：设备、系统、vendor、SDK、SoC、指纹、内核、LSPosed、Zygisk、无线独占状态。
- 不含固件的公开 ZIP 已通过 KernelSU **真实安装**，自动复用旧模块固件并安装集成 APK；部署后完整文件清单核对、启动检查与 IDLE_READY 通过，SELinux Enforcing、普通 Wi-Fi 恢复。
- 连续两次默认打包产物 SHA-256 相同；已检查 ZIP 根目录、集成 APK、许可证和源码链接，确认没有外部固件。既有运行文件和 APK 保持原哈希。

此版没有重新进行完整无线传输压力测试。真实重启与传输覆盖沿用下方 v0.3.5 记录；此次新增验证聚焦获取工具和安装器，不把隔离测试称作全新系统的实测。

## v0.3.5：原生会话与重复发现

验证日期：2026-11-20。模块 v0.3.5，兼容 APK v0.4.5。

- KernelSU 真实安装与集成 APK 自动安装通过。
- 安装拒绝测试 13 项通过，含错误硬件、系统、内核、框架、小米互传和载荷损坏。
- 原生启动结构已在真实重启中验证；最终更新后全部运行文件哈希匹配。
- 隔离模拟系统/内核变化会停用模块；无本次开机批准时启动入口拒绝执行。
- 连续三轮重新进入分享，均发现目标 iPhone；每轮退出恢复普通 Wi-Fi。
- 图片分享自动启动并发现目标设备；控制中心磁贴直达接收页。
- 用户从真实文件管理和相册入口复核，重复搜索均正常。
- SELinux 保持 Enforcing。

之前相同无线载荷已通过 131 B 和 16 MiB 双向回传及哈希核对。本轮重点验证触发机制和重复发现，没有重新进行完整传输压力测试。

修复重复搜索：小米互传原生 mDNS socket 加入 xos0 的多播组后，未显式设置发送网卡。兼容 Hook 将符合 ff02::fb:5353、源端口 5353、xos0 条件的 socket 绑定到该发送网卡，并设置 hop limit 255。修复后连续三轮发现通过，保留原生蓝牙行为。
