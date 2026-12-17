# K90 固件获取 App

一个只在手机上从三星官方 FUS 服务器获取 S24 Ultra EZIF 固件（`amss20.bin`）的小应用。应用不包含固件字节；内置的配方（`assets/recipe.json`）只有偏移、长度与哈希，获取后先校验 SHA-256，再保存到手机的 `Download/s24u-amss20.bin`。

## 使用

1. 从 Releases 下载并安装 `annibale-AirDrop-firmware-fetcher.apk`（Android 13 及以上，不需要 root）。
2. 打开「K90 固件获取」，点“开始获取固件”。
3. 等到显示“已保存到 Download/s24u-amss20.bin”，然后在 KernelSU / SukiSU 管理器里刷入模块 ZIP，安装器会自动导入固件。

## 源码

- `src/org/annibale/firmware/FirmwareFetcher.java`：`firmware/get_amss20.py` 的 Java 移植（FUS 协议、AES-128-ECB、raw deflate、LZ4、稀疏块与 EROFS extent 还原、SHA-256 校验）。
- `Json.java`、`Recipe.java`：读取内置的位置文件。
- `MainActivity.java`：简单界面与写入 Download（MediaStore）。
- `assets/recipe.json`：来自 `firmware/recipe/S928BXXU6EZIF.json`，只含偏移、长度和哈希。

## 构建

需要 JDK 17 与 Android SDK（`platforms/android-36`、`build-tools/36.0.0`）：

```powershell
$env:JAVA_HOME = '...\jdk-17'
$env:ANDROID_HOME = '...\Android\Sdk'
python build.py
```

默认输出 `build/K90-Firmware-Fetcher.apk`，并在没有指定密钥时生成测试签名密钥。正式发布请用环境变量 `FETCHER_KEYSTORE`、`FETCHER_KEYSTORE_PASS`、`FETCHER_KEY_ALIAS`、`FETCHER_OUT` 指定自己的密钥与输出路径。签名用 keystore 不要提交到仓库。

## 验证

桌面 JVM 上用同一套 Java 解码代码跑过完整获取流程：从三星 FUS 读取约 5.29 MB，解密还原后得到 6,447,168 字节，SHA-256 为 `37d409044902fb5e4eb47aff5c543adb0dfd6a56e4e38ff723feb823bc8b522f`，与 `get_amss20.py` 的结果一致。Android 端界面与写入 Download 需要在手机上实际点一次。
