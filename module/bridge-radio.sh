#!/system/bin/sh
# XosBridge session operations map to the resident coex backend:
# begin -> start owly/AWDL; release -> keep XOS resident so the Wonder provider
# does not unbind (session traffic/routes stop); shutdown -> quiesce stops owly.
set -eu
case "${1:-status}" in
 enter) exec /system/bin/sh /data/adb/annibale-xos/radio.sh awdl-start ;;
 restore) exec /system/bin/sh /data/adb/annibale-xos/radio.sh awdl-stop ;;
 *) exec /system/bin/sh /data/adb/annibale-xos/radio.sh "$@" ;;
esac
