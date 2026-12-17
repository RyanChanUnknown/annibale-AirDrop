#!/system/bin/sh
# Keep Xiaomi Share's main process in the foreground so MiAirDrop's ReceiveWindow
# hook can follow mishare_switch_status, and mirror the stock AirDrop advertising
# (the BLE advertiser used by "Share with Apple devices") while the "everyone"
# switch is on.
set -u
moddir=${0%/*}
root=/data/adb/annibale-xos
state=$root/state
pkg=com.miui.mishare.connectivity
comp=$pkg/.MiShareService
active=$state/discover.active

log() { echo "$(date +%H:%M:%S) $*"; }
main_pid() { pidof "$pkg" 2>/dev/null | awk '{print $1}'; }
start_foreground() {
  am start-foreground-service -a com.miui.mishare.action.START_MISHARE_FOREGROUND -n "$comp" >/dev/null 2>&1
}
start_discover() {
  am start-foreground-service -a com.miui.mishare.action.AIRDROP_FORCE_START_DISCOVER -n "$comp" >/dev/null 2>&1
}
stop_discover() {
  am start-foreground-service -a com.miui.mishare.action.AIRDROP_FORCE_STOP_DISCOVER -n "$comp" >/dev/null 2>&1
}

# The patched coex WLAN driver can crash its firmware when the system suspends
# while AWDL is active (MHI RDDM -> PT runtime recovering -> Wi-Fi disconnected).
# Hold a kernel wake lock for the whole lifetime of the watcher (the user
# accepts the battery cost) so suspend never enters the WLAN WoW-offload path.
# The lock is released only when the watcher exits / the supervisor stops.
if test -w /sys/power/wake_lock && test -w /sys/power/wake_unlock; then wake_ok=1; else wake_ok=0; fi
wake_held=0
wake_lock() {
  test "$wake_ok" = 1 || return 0
  test "$wake_held" = 1 && return 0
  if printf '%s\n' k90_airdrop > /sys/power/wake_lock 2>/dev/null; then
    wake_held=1
    log "wakelock HELD (keep-awake until watcher exit)"
  else
    wake_ok=0
    log "wakelock acquire failed; disabled"
  fi
}
wake_unlock() {
  test "$wake_ok" = 1 || return 0
  test "$wake_held" = 1 || return 0
  printf '%s\n' k90_airdrop > /sys/power/wake_unlock 2>/dev/null || true
  wake_held=0
  log "wakelock released"
}
trap 'wake_unlock; exit 0' TERM INT HUP
trap 'wake_unlock' EXIT
wake_lock

rm -f "$active"
discover=0
log "watcher start"
for i in $(seq 1 60); do
  test "$(getprop sys.boot_completed)" = 1 && break
  sleep 1
done
# LSPosed only injects modules after user-0 credential-encrypted storage is
# available. Starting MiShareService before that leaves an un-hooked service
# that never follows the switch (observed after a cold boot). Wait for unlock
# and verify the module's own hook log before entering the watch loop.
for i in $(seq 1 180); do
  ce=$(getprop sys.user.0.ce_available 2>/dev/null)
  if test "$ce" = true || test "$ce" = 1; then break; fi
  sleep 1
done
log "boot ready: ce_available=$(getprop sys.user.0.ce_available 2>/dev/null)"
sleep 6
hooks_ok=0
for attempt in $(seq 1 5); do
  if test -e "$state/stop-watch"; then break; fi
  logcat -c 2>/dev/null || true
  start_foreground
  sleep 6
  if logcat -d -s AnnibaleXosCompat:V 2>/dev/null | grep -q 'HOOK_ACTIVE version='; then
    hooks_ok=1
    log "foreground service started with LSPosed hooks (attempt=$attempt)"
    break
  fi
  pid=$(main_pid)
  if test -n "$pid"; then
    log "LSPosed hooks not visible (attempt=$attempt pid=$pid); restarting MiShareService"
    kill -9 "$pid" 2>/dev/null || true
    sleep 2
  else
    log "MiShareService not running yet (attempt=$attempt); retrying"
  fi
done
if test "$hooks_ok" != 1; then
  log "WARNING: LSPosed hooks were not confirmed during startup"
fi
while test ! -e "$state/stop-watch"; do
  if test -e "$moddir/disable" || test -e "$moddir/remove"; then break; fi
  sw=$(settings get system mishare_switch_status 2>/dev/null)
  case "$sw" in ''|*[!0-9]*) sw=0 ;; esac
  wake_lock
  pid=$(main_pid)
  if test -z "$pid"; then
    want_on=0
    if test "$sw" = 2 || test "$discover" = 1; then want_on=1; fi
    log "main process absent (switch=$sw discover=$discover want_on=$want_on); starting foreground service"
    rm -f "$active"
    discover=0
    start_foreground
    sleep 2
    if test "$want_on" = 1; then
      settings put system mishare_switch_status 2 2>/dev/null || true
      wake_lock
      log "re-applied mishare_switch_status=2 after service restart"
    fi
    sleep 1
    continue
  fi
  if test "$sw" = 2; then
    if test "$discover" = 0 || test ! -e "$active"; then
      log "switch=2 -> start background AirDrop discover/advertiser"
      start_discover
      discover=1
      : > "$active"
      sleep 1
    fi
  else
    if test "$discover" = 1 || test -e "$active"; then
      log "switch=$sw -> stop background discover"
      stop_discover
      discover=0
      rm -f "$active"
      sleep 1
    fi
  fi
  sleep 1
done
if test "$discover" = 1 || test -e "$active"; then stop_discover; fi
rm -f "$active"
log "watcher exit"
