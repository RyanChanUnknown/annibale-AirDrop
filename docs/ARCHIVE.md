# 已归档版本

## v0.3.x：无线独占后端（不支持 Wi-Fi 共存）

- 版本：v0.3.5、v0.3.6（模块 v0.3.6 / 兼容 APK v0.4.5）。
- 行为：AirDrop 发送/接收会话期间无线由 AirDrop 独占，普通 Wi-Fi 会暂时断开；会话结束后由原版桥接恢复 Wi-Fi。不支持与 Wi-Fi 共存。
- 适配范围：OS4.0.5.0.XPKCNXM 等当时的固定组合（REDMI K90、小米互传 5.5.0_20261029_1004）；不适用于 OS4.0.7.0。
- 归档原因：已被支持 5 GHz STA + AWDL 共存的 `0.4.5-coex-4.0.7-keepawake`（LSPosed 合并模块 `0.4.8-merged`）取代。
- 归档位置：
  - 源码分支：`archive/v0.3.x-exclusive-wifi`，指向共存改造前的提交 `6824b540`。
  - 标签：`v0.3.5`、`v0.3.6`。
  - Releases：v0.3.5 和 v0.3.6 已转为草稿，不在公开 Releases 列表显示；历史资产仍保留在草稿中。
  - 固件获取工具：已以 `annibale-AirDrop-firmware-tools.zip` 的名称随当前版本发布。
- 仅作历史记录保留，不推荐安装。
