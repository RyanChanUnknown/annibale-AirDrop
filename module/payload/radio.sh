#!/system/bin/sh
# K90 AirDrop coexisting backend.
#
# prepare      (once per boot, before XosBridge starts): swap in the patched
#              coexisting WLAN driver + candidate firmware, restore Wi-Fi,
#              publish the Wonder provider and keep it resident.
# awdl-start   (Xiaomi Share session begin): lazily initialize Wonder/AWDL on
#              the first session of this boot, then start owly/xos0.
# awdl-stop    (session release): keep owly/xos0 alive. Stopping owly lets
#              Wonder see its physical device go down and unbind the provider;
#              a later awdl-start then fails with "provider not published"
#              until reboot. Keeping the XOS session resident makes off->on
#              reuse reliable; only receive/advertising/session state stops.
# quiesce      supervisor shutdown: stop owly and routes (provider remains).
# restore      alias for quiesce (a live driver swap back to stock is avoided
#              because after a coex session the stock driver may not associate
#              until the next reboot).
set -u

R=/data/adb/annibale-xos
STATE=$R/state
RADIO=$R/radio
NATIVE=$R/native
BB=/data/adb/ksu/bin/busybox
W=/sys/module/qca_cld3_kiwi_v2
AMSS=/vendor/firmware_mnt/image/kiwi/amss20.bin
STOCK=/vendor_dlkm/lib/modules/qca_cld3_kiwi_v2.ko
PCI=/sys/bus/pci/devices/0000:01:00.0/power/control
CAND=37d409044902fb5e4eb47aff5c543adb0dfd6a56e4e38ff723feb823bc8b522f
ORIG=3044b0b5452b8b42405705121332ecb7f23ff1c63c519472d2f87f5abd92e359
STOCK_HASH=0da71e2b38336c65a7a6f6ff1908b2c962d0269d245d24ec5c11d9d14d31ae81
IFACE=xos0
TABLE=10074
LOG=$STATE/coex.log

mkdir -p "$STATE" "$NATIVE" "$RADIO"
umask 077

if test "$(readlink /proc/self/ns/mnt)" != "$(readlink /proc/1/ns/mnt)"; then
  exec "$BB" nsenter -t 1 -m /system/bin/sh "$0" "$@"
fi

log() {
  ts=$(date +%H:%M:%S)
  echo "$ts $*"
  printf '%s %s\n' "$ts" "$*" >>"$LOG"
}

setstatus() {
  printf '%s\n' "$1" >"$STATE/status"
  printf '%s\n' "$1" >"$NATIVE/status"
}

boot_id() { cat /proc/sys/kernel/random/boot_id; }
state_get() { sed -n "s/^$1=//p" "$2" 2>/dev/null | head -n 1; }
param() { cat "$W/parameters/$1" 2>/dev/null | head -n 1; }
hash_check() { echo "$1  $2" | sha256sum -c - >/dev/null 2>&1; }

# ---------------------------------------------------------------------------
# xos0 routing (same rules the previously validated exclusive backend used)
# ---------------------------------------------------------------------------
clean_routes() {
  for priority in 10980 10981 10982; do
    while ip -6 rule del priority "$priority" 2>/dev/null; do :; done
  done
  ip -6 route flush table "$TABLE" 2>/dev/null || true
}

ensure_rule() {
  prio="$1"
  pattern="$2"
  shift 2
  matches=$(printf '%s\n' "$rules_dump" | grep -cE "^$prio:[[:space:]]+$pattern[[:space:]]*$" || true)
  total=$(printf '%s\n' "$rules_dump" | grep -cE "^$prio:[[:space:]]" || true)
  if test "$matches" = 1 && test "$total" = 1; then
    return 0
  fi
  while ip -6 rule del priority "$prio" 2>/dev/null; do :; done
  ip -6 rule add priority "$prio" "$@"
}

routes() {
  addr=$(ip -6 -o addr show dev "$IFACE" scope link 2>/dev/null | grep -vE 'tentative|dadfailed' | awk '$3=="inet6"{sub(/\/.*/, "", $4); print $4; exit}')
  case "$addr" in fe80:*) ;; *) return 1 ;; esac
  ip -6 route replace fe80::/64 dev "$IFACE" table "$TABLE"
  ip -6 route replace ff00::/8 dev "$IFACE" table "$TABLE"
  rules_dump=$(ip -6 rule show 2>/dev/null || true)
  ensure_rule 10980 "from all[[:space:]]+to fe80::/64[[:space:]]+oif $IFACE[[:space:]]+uidrange 0-0[[:space:]]+lookup $TABLE" to fe80::/64 oif "$IFACE" uidrange 0-0 lookup "$TABLE"
  ensure_rule 10981 "from all[[:space:]]+to ff00::/8[[:space:]]+oif $IFACE[[:space:]]+uidrange 0-0[[:space:]]+lookup $TABLE" to ff00::/8 oif "$IFACE" uidrange 0-0 lookup "$TABLE"
  ensure_rule 10982 "from $addr(/128)?[[:space:]]+lookup $TABLE" from "$addr/128" lookup "$TABLE"
}

runner_alive() {
  pid=$(cat "$STATE/runner.pid" 2>/dev/null || true)
  case "$pid" in ''|*[!0-9]*) return 1 ;; esac
  if ! kill -0 "$pid" 2>/dev/null; then return 1; fi
  tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -q "owly-xosd $IFACE "
}

# Stop owly/xos0. Never delete wonder0: the provider and Wonder session are
# deliberately kept resident for the whole boot.
stop_runner() {
  pid=$(cat "$STATE/runner.pid" 2>/dev/null || true)
  case "$pid" in
   ''|*[!0-9]*) ;;
   *)
    if kill -0 "$pid" 2>/dev/null && tr '\0' ' ' < "/proc/$pid/cmdline" 2>/dev/null | grep -qE "(owly-xosd|houji-owly-app) $IFACE "; then
      kill -TERM "$pid" 2>/dev/null || true
      for i in $(seq 1 25); do
        if ! kill -0 "$pid" 2>/dev/null; then break; fi
        sleep 0.2
      done
      if kill -0 "$pid" 2>/dev/null; then
        kill -KILL "$pid" 2>/dev/null || true
        sleep 0.3
      fi
    fi ;;
  esac
  rm -f "$STATE/runner.pid"
  for i in $(seq 1 30); do
    if test ! -e "/sys/class/net/$IFACE"; then break; fi
    sleep 0.1
  done
  if test -e "/sys/class/net/$IFACE"; then
    log "stop_runner: $IFACE still exists after owly exit"
  fi
  clean_routes
}

# ---------------------------------------------------------------------------
# Wi-Fi service restore after a driver swap (uses saved_wifi/saved_scan set by
# prepare; rollback also calls this).
# ---------------------------------------------------------------------------
start_wifi_services() {
  setprop sys.xos.exclusive 0
  start vendor.cnd 2>/dev/null || true
  start vendor.wifi_hal_legacy 2>/dev/null || true
  for i in $(seq 1 120); do
    if test "$(getprop init.svc.vendor.cnd)" = running && test "$(getprop init.svc.vendor.wifi_hal_legacy)" = running; then break; fi
    sleep 0.25
  done
  if test "$(getprop init.svc.wpa_supplicant)" != running; then
    start wpa_supplicant 2>/dev/null || true
  fi
  for i in $(seq 1 120); do
    if test -e /sys/class/net/wlan0; then break; fi
    sleep 0.25
  done
  if test "${saved_scan:-1}" = 1; then
    cmd wifi set-scan-always-available enabled >/dev/null 2>&1 || true
  else
    cmd wifi set-scan-always-available disabled >/dev/null 2>&1 || true
  fi
  if test "${saved_wifi:-1}" = 1; then
    cmd wifi set-wifi-enabled enabled >/dev/null 2>&1 || true
    for i in $(seq 1 70); do
      if cmd wifi status 2>/dev/null | grep -q 'Wifi is connected to'; then break; fi
      if test $((i % 15)) = 0; then cmd wifi start-scan >/dev/null 2>&1 || true; fi
      sleep 0.5
    done
  else
    cmd wifi set-wifi-enabled disabled >/dev/null 2>&1 || true
  fi
  log "start_wifi_services: cnd=$(getprop init.svc.vendor.cnd) hal=$(getprop init.svc.vendor.wifi_hal_legacy) supp=$(getprop init.svc.wpa_supplicant) wifi_on=$(settings get global wifi_on) connected=$(cmd wifi status 2>/dev/null | grep -c 'Wifi is connected to') wlan0=$(test -e /sys/class/net/wlan0 && echo yes || echo no)"
}

# Best-effort live rollback to stock. After a coex session has been active the
# stock driver may not associate until the next reboot; this is only used when
# prepare fails before/while loading the patched driver, never per session.
rollback_after_swap() {
  log "rollback: start"
  stop_runner 2>/dev/null || true
  if test -e /sys/class/net/wonder0; then iw dev wonder0 del 2>/dev/null || true; fi
  if test -d /sys/module/wonder; then
    "$BB" timeout -s TERM -k 2 10 rmmod wonder 2>/dev/null || true
  fi
  if test -e /sys/module/houji_wonder_bridge/parameters/pt_release; then
    for i in $(seq 1 25); do
      echo 1 > /sys/module/houji_wonder_bridge/parameters/pt_release 2>/dev/null || true
      st=$(cat /sys/module/houji_wonder_bridge/parameters/pt_release 2>/dev/null || true)
      case "$st" in *"released=1"*) break ;; esac
      sleep 0.2
    done
    log "rollback: pt_release=$(cat /sys/module/houji_wonder_bridge/parameters/pt_release 2>/dev/null || true)"
  fi
  if test -e "$W/parameters/pt_exclusive"; then
    for i in $(seq 1 25); do
      if "$BB" timeout -s TERM -k 2 10 rmmod qca_cld3_kiwi_v2 2>/dev/null; then break; fi
      sleep 0.3
    done
  fi
  if test -d /sys/module/houji_wonder_bridge; then
    "$BB" timeout -s TERM -k 2 10 rmmod houji_wonder_bridge 2>/dev/null || true
  fi
  if grep -q " $AMSS " /proc/1/mountinfo 2>/dev/null; then
    umount "$AMSS" 2>/dev/null || "$BB" umount "$AMSS" 2>/dev/null || true
  fi
  if ! test -d "$W"; then
    echo auto > "$PCI" 2>/dev/null || true
    "$BB" timeout -s TERM -k 2 25 insmod "$STOCK" 2>/dev/null || true
    sleep 1
  fi
  echo auto > "$PCI" 2>/dev/null || true
  start_wifi_services
  log "rollback: module_present=$(test -d "$W" && echo yes || echo no) firmware=$(sha256sum "$AMSS" 2>/dev/null | awk '{print $1}')"
}

# ---------------------------------------------------------------------------
# prepare: once per boot
# ---------------------------------------------------------------------------
prepare() {
  if test -f "$STATE/coex.ready" && test "$(state_get boot_id "$STATE/coex.ready")" = "$(boot_id)" && test -e "$W/parameters/pt_exclusive"; then
    if grep -q 'published=1' "$W/parameters/pt_activate" 2>/dev/null; then
      log "prepare: already prepared this boot; pt=$(param pt_activate)"
      return 0
    fi
    log "prepare: ready marker present but provider not published; pt=$(param pt_activate)"
    return 1
  fi
  rm -f "$STATE/coex.ready" "$STATE/wonder.ready"
  setstatus COEX_PREPARING
  log "prepare: start"
  if test "$(id -u)" != 0 || test "$(getprop ro.product.device)" != annibale || test "$(getprop ro.build.version.incremental)" != OS4.0.7.0.XPKCNXM; then
    log "prepare: wrong root/device/OS"
    setstatus COEX_FAILED
    return 1
  fi
  if test -e "$W/parameters/pt_exclusive" || test -d /sys/module/houji_wonder_bridge || test -d /sys/module/wonder; then
    log "prepare: existing WLAN/bridge/wonder state is not a clean stock boot"
    setstatus COEX_FAILED
    return 1
  fi
  if ! hash_check "$STOCK_HASH" "$STOCK"; then log "prepare: stock WLAN ko hash mismatch"; setstatus COEX_FAILED; return 1; fi
  if ! hash_check "$ORIG" "$AMSS"; then log "prepare: stock firmware hash mismatch (reboot to clean state)"; setstatus COEX_FAILED; return 1; fi
  if test -f "$R/firmware/ezif.bin" && hash_check "$CAND" "$R/firmware/ezif.bin"; then
    cp -f "$R/firmware/ezif.bin" "$RADIO/amss20.bin" || { log "prepare: cannot stage candidate firmware"; setstatus COEX_FAILED; return 1; }
  fi
  if ! hash_check "$CAND" "$RADIO/amss20.bin"; then log "prepare: candidate firmware missing/mismatch"; setstatus COEX_FAILED; return 1; fi
  chown system:system "$RADIO/amss20.bin" 2>/dev/null || true
  chmod 440 "$RADIO/amss20.bin" 2>/dev/null || true
  chcon u:object_r:firmware_file:s0 "$RADIO/amss20.bin" 2>/dev/null || true

  saved_wifi=$(settings get global wifi_on)
  saved_scan=$(settings get global wifi_scan_always_enabled)
  case "$saved_wifi" in 0|1) ;; *) saved_wifi=1 ;; esac
  case "$saved_scan" in 0|1) ;; *) saved_scan=1 ;; esac
  country=$(cmd wifi get-country-code 2>/dev/null | sed -n 's/^Wifi Country Code = \([A-Z][A-Z]\)$/\1/p')
  if test -z "$country" && test -s "$STATE/stock-reg.txt"; then
    country=$(sed -n 's/^country \([A-Z][A-Z]\):.*/\1/p' "$STATE/stock-reg.txt" | head -n 1)
  fi
  test -n "$country" || country=CN
  log "prepare: wifi=$saved_wifi scan=$saved_scan country=$country"

  cmd wifi set-scan-always-available disabled >/dev/null 2>&1 || true
  if test "$saved_wifi" = 1; then
    cmd wifi set-wifi-enabled disabled >/dev/null 2>&1 || true
    for i in $(seq 1 80); do
      if cmd wifi status 2>/dev/null | grep -q 'Wifi is disabled'; then break; fi
      sleep 0.1
    done
  fi
  stop vendor.cnd 2>/dev/null || true
  stop vendor.wifi_hal_legacy 2>/dev/null || true
  stop wpa_supplicant 2>/dev/null || true
  for i in $(seq 1 200); do
    if test "$(getprop init.svc.vendor.cnd):$(getprop init.svc.vendor.wifi_hal_legacy):$(getprop init.svc.wpa_supplicant)" = stopped:stopped:stopped && test "$(cat "$W/refcnt" 2>/dev/null || echo x)" = 0; then break; fi
    if test $((i % 25)) = 0; then stop vendor.wifi_hal_legacy 2>/dev/null || true; fi
    sleep 0.1
  done
  if test "$(getprop init.svc.vendor.cnd):$(getprop init.svc.vendor.wifi_hal_legacy):$(getprop init.svc.wpa_supplicant)" != stopped:stopped:stopped || test "$(cat "$W/refcnt" 2>/dev/null || echo x)" != 0 || test -n "$(ls -A "$W/holders" 2>/dev/null)"; then
    log "prepare: WLAN did not quiesce; restoring services without a driver swap"
    start_wifi_services
    setstatus COEX_FAILED
    return 1
  fi

  if ! "$BB" timeout -s TERM -k 2 25 rmmod qca_cld3_kiwi_v2 2>/dev/null; then
    log "prepare: rmmod stock WLAN failed; restoring services"
    start_wifi_services
    setstatus COEX_FAILED
    return 1
  fi
  for i in $(seq 1 50); do
    if test ! -e /dev/wlan && test ! -d "$W"; then break; fi
    sleep 0.1
  done
  if test -d "$W" || test -e /dev/wlan; then
    log "prepare: stock WLAN modules not fully unloaded after rmmod"
    rollback_after_swap
    setstatus COEX_FAILED
    return 1
  fi
  log "prepare: stock WLAN unloaded"

  if ! mount --bind "$RADIO/amss20.bin" "$AMSS"; then log "prepare: firmware bind mount failed"; rollback_after_swap; setstatus COEX_FAILED; return 1; fi
  if ! "$BB" mount -i -o remount,bind,ro,nosuid,relatime "$RADIO/amss20.bin" "$AMSS"; then log "prepare: firmware remount failed"; rollback_after_swap; setstatus COEX_FAILED; return 1; fi
  if ! grep -q " $AMSS " /proc/1/mountinfo || ! hash_check "$CAND" "$AMSS"; then log "prepare: mounted firmware verification failed"; rollback_after_swap; setstatus COEX_FAILED; return 1; fi
  if ! "$BB" timeout -s TERM -k 2 15 insmod "$RADIO/houji_wonder_bridge.ko" 2>/dev/null; then log "prepare: bridge insmod failed"; rollback_after_swap; setstatus COEX_FAILED; return 1; fi
  echo on > "$PCI" 2>/dev/null || true
  if ! "$BB" timeout -s TERM -k 2 30 insmod "$R/qca_cld3_kiwi_v2.ko" \
      country_code="$country" \
      pt_exclusive=0 \
      pt_sta_coexist=1 \
      pt_coex_5g_override=1 \
      pt_zero_serial=1 \
      pt_rx_metadata=1 \
      pt_vht80=1 \
      pt_vht80_2ss=1 \
      pt_rx_capacity_4224=1 \
      pt_rate_observe=0 \
      pt_tx_observe=0 \
      pt_single_ring=0 \
      pt_rx_phy_peer=02:00:00:00:00:01 \
      pt_remote_multi=1 \
      pt_remote_assoc=0 \
      pt_remote_ast_override=1 \
      pt_remote_hash_override=1 \
      pt_remote_reo=2 \
      pt_remote_rx_window=256 \
      pt_tx_ampdu=1 \
      pt_dynamic_rate=1 \
      pt_tx_backpressure=1 \
      pt_fw_addba=0 \
      pt_rx_msdu_buf=1 \
      pt_rx_ezif_marked=1 2>/dev/null; then
    log "prepare: patched WLAN insmod failed"
    rollback_after_swap
    setstatus COEX_FAILED
    return 1
  fi
  if test ! -e "$W/parameters/pt_exclusive" || test "$(param pt_exclusive)" != N || test "$(param pt_sta_coexist)" != Y || test "$(param pt_coex_5g_override)" != Y; then
    log "prepare: coex parameters not set as expected: exclusive=$(param pt_exclusive) coexist=$(param pt_sta_coexist) override=$(param pt_coex_5g_override)"
    rollback_after_swap
    setstatus COEX_FAILED
    return 1
  fi
  echo auto > "$PCI" 2>/dev/null || true
  start_wifi_services

  for i in $(seq 1 150); do
    if grep -q '^ready=1 ' "$W/parameters/pt_fw_caps" 2>/dev/null; then break; fi
    sleep 0.2
  done
  if ! grep -q '^ready=1 ' "$W/parameters/pt_fw_caps" 2>/dev/null; then
    log "prepare: firmware caps not ready; pt_fw_caps=$(param pt_fw_caps)"
    rollback_after_swap
    setstatus COEX_FAILED
    return 1
  fi
  for i in $(seq 1 90); do
    echo 1 > "$W/parameters/pt_activate" 2>/dev/null || true
    if grep -q 'published=1' "$W/parameters/pt_activate" 2>/dev/null; then break; fi
    sleep 0.25
  done
  if ! grep -q 'published=1' "$W/parameters/pt_activate" 2>/dev/null; then
    log "prepare: provider publish failed; pt=$(param pt_activate)"
    rollback_after_swap
    setstatus COEX_FAILED
    return 1
  fi

  {
    echo "boot_id=$(boot_id)"
    echo "country=$country"
    echo "wifi=$saved_wifi"
    echo "scan=$saved_scan"
  } >"$STATE/coex.ready.tmp"
  mv "$STATE/coex.ready.tmp" "$STATE/coex.ready"
  rm -f "$STATE/wonder.ready"
  setprop sys.xos.exclusive 0
  setstatus COEX_READY
  log "prepare: COEX backend ready; pt=$(param pt_activate)"
  return 0
}

# ---------------------------------------------------------------------------
# Wonder setup: first XOS begin of this boot only.
# ---------------------------------------------------------------------------
wonder_setup() {
  bid=$(boot_id)
  if test -f "$STATE/wonder.ready" && test "$(state_get boot_id "$STATE/wonder.ready")" = "$bid" && test -e /sys/class/net/wonder0; then
    return 0
  fi
  country=$(state_get country "$STATE/coex.ready")
  test -n "$country" || country=CN
  if ! grep -q 'published=1' "$W/parameters/pt_activate" 2>/dev/null; then
    log "wonder: provider not published (run prepare first)"
    return 1
  fi
  if ! test -d /sys/module/wonder; then
    out=$("$BB" timeout -s TERM -k 2 15 insmod "$RADIO/wonder.ko" synthetic_provider=1 2>&1); rc=$?
    log "wonder: insmod rc=$rc out=$(printf '%s' "$out" | tr '\n' ' ')"
    sleep 1
    if ! test -d /sys/module/wonder; then log "wonder: module absent after insmod"; return 1; fi
  fi
  phy=$(iw phy 2>/dev/null | awk '$0 == "Wiphy wonder" { found=1; next } found && $1 == "wiphy" && $2 == "index:" { print $3; exit }')
  case "$phy" in ''|*[!0-9]*) log "wonder: no Wiphy wonder"; return 1 ;; esac
  if ! test -e /sys/class/net/wonder0; then
    out=$("$BB" timeout -s TERM -k 2 10 "$R/wonder-init" create "$phy" 2>&1); rc=$?
    log "wonder: create rc=$rc out=$(printf '%s' "$out" | tr '\n' ' ')"
    for i in $(seq 1 40); do test -e /sys/class/net/wonder0 && break; sleep 0.1; done
  fi
  if ! test -e /sys/class/net/wonder0; then log "wonder: wonder0 missing"; return 1; fi
  ifindex=$(cat /sys/class/net/wonder0/ifindex 2>/dev/null || true)
  case "$ifindex" in ''|*[!0-9]*) log "wonder: bad wonder0 ifindex"; return 1 ;; esac
  out=$("$BB" timeout -s TERM -k 2 15 "$R/wonder-init" cache "$phy" "$ifindex" vht80-2ss-mcs9-sgi "$country" 149 2>&1); rc=$?
  log "wonder: cache rc=$rc out=$(printf '%s' "$out" | tr '\n' ' ')"
  ip link set dev wonder0 mtu 8192 2>/dev/null || true
  out=$("$BB" timeout -s TERM -k 2 10 ip link set dev wonder0 up 2>&1); rc=$?
  log "wonder: link up rc=$rc out=$(printf '%s' "$out" | tr '\n' ' ')"
  for i in $(seq 1 40); do
    if grep -q 'phase=3 error=0 closing=0 handle=1 freq=5745' "$W/parameters/pt_activate" 2>/dev/null; then
      printf 'boot_id=%s\n' "$bid" >"$STATE/wonder.ready"
      log "wonder: AWDL coex session ready; pt=$(param pt_activate)"
      return 0
    fi
    sleep 0.2
  done
  log "wonder: setup did not reach phase 3; pt=$(param pt_activate)"
  dmesg 2>/dev/null | grep -i -E 'PT coexist|hdd_pt|wonder.*(fail|error)|pt_finish|wonder_init' | tail -n 25 >>"$LOG" || true
  return 1
}

# ---------------------------------------------------------------------------
# owly user-space AWDL engine (per Xiaomi Share session)
# ---------------------------------------------------------------------------
start_xos() {
  rm -f "$STATE/runner.log"
  (
    for fd in 3 4 5 6 7 8 9; do eval "exec $fd>&-" 2>/dev/null || true; done
    exec "$BB" setsid env \
     HOUJI_OWLY_OUTGOING_VHT=2 \
     HOUJI_OWLY_ACCEPT_ADDBA=2 \
     HOUJI_OWLY_TX_ADDBA=2 \
     HOUJI_OWLY_RX_GAPS=0 \
     OWLY_COALESCE_US=1000 \
     "$R/owly-xosd" "$IFACE" amsdu ack </dev/null >"$STATE/runner.log" 2>&1
  ) &
  echo $! >"$STATE/runner.pid"
  ready=0
  for i in $(seq 1 300); do
    if grep -q "^OWLY_READY iface=$IFACE " "$STATE/runner.log" 2>/dev/null && \
       ip -6 -o addr show dev "$IFACE" scope link 2>/dev/null | grep -vE 'tentative|dadfailed' | grep -q 'fe80:'; then
      ready=1
      break
    fi
    if ! runner_alive; then break; fi
    sleep 0.1
  done
  if test "$ready" != 1; then
    log "awdl: owly not ready; log=$(tail -n 5 "$STATE/runner.log" 2>/dev/null | tr '\n' ' ')"
    return 1
  fi
  if ! routes; then
    log "awdl: xos0 route setup failed"
    return 1
  fi
  return 0
}

awdl_start() {
  if test ! -f "$STATE/coex.ready" || test "$(state_get boot_id "$STATE/coex.ready")" != "$(boot_id)" || test ! -e "$W/parameters/pt_exclusive"; then
    log "awdl: backend not prepared; running prepare on demand"
    if ! prepare; then log "awdl: prepare failed"; return 1; fi
  fi
  if ! grep -q 'published=1' "$W/parameters/pt_activate" 2>/dev/null; then
    log "awdl: provider not published; pt=$(param pt_activate)"
    return 1
  fi
  if runner_alive && ip link show dev "$IFACE" 2>/dev/null | grep -q 'UP' && \
     ip -6 -o addr show dev "$IFACE" scope link 2>/dev/null | grep -vE 'tentative|dadfailed' | grep -q 'fe80:'; then
    routes || true
    setstatus AWDL_ACTIVE
    log "awdl: already running"
    return 0
  fi
  if test -e "$STATE/runner.pid"; then stop_runner; fi
  if ! wonder_setup; then setstatus COEX_FAILED; log "awdl: wonder setup failed"; return 1; fi
  if ! start_xos; then setstatus COEX_FAILED; log "awdl: owly start failed"; return 1; fi
  setstatus AWDL_ACTIVE
  log "awdl: started; pt=$(param pt_activate)"
  log "awdl: wifi=$(cmd wifi status 2>/dev/null | sed -n '4p' | head -c 240)"
  return 0
}

awdl_stop() {
  clean_routes
  if runner_alive; then
    setstatus AWDL_IDLE
    log "awdl: session released; owly/xos0 kept alive for reuse; pt=$(param pt_activate) wifi=$(cmd wifi status 2>/dev/null | sed -n '4p' | head -c 240)"
  else
    if test -f "$STATE/coex.ready" && test "$(state_get boot_id "$STATE/coex.ready")" = "$(boot_id)"; then
      setstatus COEX_READY
    fi
    log "awdl: session released (owly not running); pt=$(param pt_activate)"
  fi
  return 0
}

quiesce() {
  if runner_alive || test -e "/sys/class/net/$IFACE" || test -e "$STATE/runner.pid"; then
    stop_runner
  fi
  clean_routes
  if test -f "$STATE/coex.ready" && test "$(state_get boot_id "$STATE/coex.ready")" = "$(boot_id)"; then
    setstatus COEX_READY
  fi
  log "quiesce: owly stopped (provider/Wonder/WLAN stay resident until reboot); pt=$(param pt_activate)"
  return 0
}

status() {
  echo "status=$(cat "$STATE/status" 2>/dev/null || echo UNKNOWN)"
  echo "coex.ready=$(cat "$STATE/coex.ready" 2>/dev/null | tr '\n' ' ')"
  echo "wonder.ready=$(cat "$STATE/wonder.ready" 2>/dev/null | tr '\n' ' ')"
  echo "pt_activate=$(param pt_activate)"
  echo "exclusive=$(getprop sys.xos.exclusive)"
  cmd wifi status 2>/dev/null | sed -n '1,4p'
}

if test "$(id -u)" != 0 && test "${1:-status}" != status; then
  echo "radio.sh: root required"
  exit 1
fi
case "${1:-status}" in
  status) status ;;
  prepare|idle)
    exec 9>"$STATE/radio.lock"
    "$BB" flock -n 9 9>&9 || { log "radio: busy"; exit 1; }
    prepare; exit $? ;;
  awdl-start|enter)
    exec 9>"$STATE/radio.lock"
    "$BB" flock -n 9 9>&9 || { log "radio: busy"; exit 1; }
    awdl_start; exit $? ;;
  awdl-stop|leave)
    exec 9>"$STATE/radio.lock"
    "$BB" flock -n 9 9>&9 || { log "radio: busy"; exit 1; }
    awdl_stop; exit $? ;;
  quiesce|restore)
    exec 9>"$STATE/radio.lock"
    "$BB" flock -n 9 9>&9 || { log "radio: busy"; exit 1; }
    quiesce; exit $? ;;
  *)
    echo "usage: $0 prepare|awdl-start|awdl-stop|quiesce|restore|status" >&2
    exit 2 ;;
esac
