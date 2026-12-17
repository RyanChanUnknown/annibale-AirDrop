#!/system/bin/sh
set -eu
moddir=${0%/*}
root=/data/adb/annibale-xos
expected="$(cat /proc/sys/kernel/random/boot_id):$(sha256sum "$moddir/files.sha256" | awk '{print $1}')"
test ! -e "$moddir/disable" && test ! -e "$moddir/remove" &&
test "$(cat "$root/state/boot-approved" 2>/dev/null || true)" = "$expected" || { echo ERROR=BOOT_GUARD_CLOSED; exit 1; }
switch=$(settings get system mishare_switch_status 2>/dev/null || true)
if test "$switch" = 2; then
 settings put system mishare_switch_status 1
 echo "AirDrop receive: OFF"
else
 settings put system mishare_switch_status 2
 echo "AirDrop receive: ON (discoverable by everyone, stock 10 minute window)"
fi
