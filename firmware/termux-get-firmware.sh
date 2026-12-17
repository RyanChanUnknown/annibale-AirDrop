#!/data/data/com.termux/files/usr/bin/sh
# annibale-AirDrop: 在手机上用 Termux 获取 S24 Ultra EZIF 固件（不需要电脑）。
# 用法：sh firmware/termux-get-firmware.sh [-o 输出文件]
set -eu

HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
OUT=/sdcard/Download/s24u-amss20.bin

while [ $# -gt 0 ]; do
  case "$1" in
    -o|--out)
      [ $# -ge 2 ] || { echo "用法：sh $0 [-o /sdcard/Download/s24u-amss20.bin]"; exit 2; }
      OUT=$2
      shift 2
      ;;
    -h|--help)
      echo "用法：sh $0 [-o /sdcard/Download/s24u-amss20.bin]"
      exit 0
      ;;
    *)
      echo "未知参数：$1" >&2
      echo "用法：sh $0 [-o /sdcard/Download/s24u-amss20.bin]" >&2
      exit 2
      ;;
  esac
done

if ! command -v python >/dev/null 2>&1; then
  echo "没有找到 Python。请先在 Termux 运行： pkg install python"
  exit 1
fi

case "$OUT" in
  /sdcard/*)
    if [ ! -d /sdcard/Download ]; then
      echo "无法访问 /sdcard/Download。请先在 Termux 运行： termux-setup-storage，并按提示允许访问文件。"
      exit 1
    fi
    ;;
esac

python -B "$HERE/get_amss20.py" -o "$OUT"

echo
echo "完成：$OUT"
echo "接下来在 KernelSU / SukiSU 管理器里安装模块 ZIP，安装器会自动导入这个固件。"
