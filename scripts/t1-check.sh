#!/usr/bin/env bash
# T1 の実機確認（オーケストレーター用）。プローブが配信中であることが前提。
#   bash scripts/t1-check.sh scenes          ホーム → aura-3d-maps → 体験用のゲーム → クイック設定 を順に開き、
#                                            それぞれで PC から /latest.jpg と /stats.json を取る
#   bash scripts/t1-check.sh watch <秒>       /stats.json と画面の状態を 1 秒ごとに記録する（脱着の確認用）
#   bash scripts/t1-check.sh load <名前> <秒> 体験用のゲームを起動したまま、5 秒ごとに統計とプロセスの CPU を記録する
#   scenes と load は、体験用のゲーム（Godot の OpenXR）のパッケージ名を環境変数 GAME_PACKAGE で渡す
# 出力: build/t1/check-<日時>/
set -u
export MSYS_NO_PATHCONV=1
ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
PKG=io.github.yamichi77.auraviewshare
GAME="${GAME_PACKAGE:-}"  # 体験用のゲームのパッケージ名（scenes と load で使う）
case "${1:-}" in
  scenes|load) [ -n "$GAME" ] || { echo "GAME_PACKAGE に体験用のゲームのパッケージ名を入れてください" >&2; exit 2; } ;;
esac
a() { "$ADB" "$@"; }

ip=$(a shell ip -4 addr show wlan0 | tr -d '\r' | awk '/inet /{sub(/\/.*/, "", $2); print $2; exit}')
[ -n "$ip" ] || { echo "AURA の wlan0 の IP が取れません" >&2; exit 1; }
base="http://$ip:8080"
OUT="build/t1/check-$(date +%Y%m%d-%H%M%S)-${1:-x}${2:+-$2}"
mkdir -p "$OUT"
LOG="$OUT/log.txt"
log() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$LOG"; }
log "base=$base"

grab() {
  local name="$1"
  curl -s -m 5 -o "$OUT/$name.jpg" -w "%{http_code} %{size_download}B" "$base/latest.jpg" > "$OUT/$name.http"
  log "$name latest.jpg: $(cat "$OUT/$name.http")"
  log "$name stats: $(curl -s -m 5 "$base/stats.json")"
}

case "${1:-}" in
  scenes)
    a shell input keyevent KEYCODE_HOME; sleep 6; grab home
    a shell am start -S -W -n io.github.yamichi77.aura3dmaps/.MainActivity >>"$LOG" 2>&1; sleep 14; grab maps3d
    a shell am force-stop io.github.yamichi77.aura3dmaps
    a shell am start -S -W -n "$GAME/com.godot.game.GodotAppLauncher" >>"$LOG" 2>&1; sleep 14; grab game
    a shell am force-stop "$GAME"
    a shell input keyevent KEYCODE_HOME; sleep 2
    a shell cmd statusbar expand-settings >>"$LOG" 2>&1; sleep 4; grab quicksettings
    a shell cmd statusbar collapse >>"$LOG" 2>&1
    a shell input keyevent KEYCODE_HOME
    ;;
  watch)
    secs="${2:-60}"
    for i in $(seq 1 "$secs"); do
      w=$(a shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1)
      s=$(curl -s -m 2 "$base/stats.json" || echo "(no response)")
      log "t=$i $w $s"
      sleep 1
    done
    ;;
  load)
    name="${2:-load}"; secs="${3:-180}"
    a shell am start -S -W -n "$GAME/com.godot.game.GodotAppLauncher" >>"$LOG" 2>&1
    log "load $name start, ${secs}s"
    end=$(( $(date +%s) + secs ))
    while [ "$(date +%s)" -lt "$end" ]; do
      log "stats: $(curl -s -m 3 "$base/stats.json")"
      log "top: $(a shell top -b -n 1 -o PID,%CPU,RES,CMDLINE | tr -d '\r' | grep -E "$PKG|$GAME|surfaceflinger|systemui" | tr -s ' ' | tr '\n' '|')"
      log "thermal: $(a shell dumpsys thermalservice | tr -d '\r' | grep -E 'Thermal Status|mName=(CPU0|frame_temp_ntc0|sys-therm-7)' | tr -s ' \t' ' ' | tr '\n' '|')"
      sleep 5
    done
    curl -s -m 5 -o "$OUT/$name-end.jpg" "$base/latest.jpg"
    a shell am force-stop "$GAME"
    log "load $name done"
    ;;
  *)
    echo "使い方: bash scripts/t1-check.sh {scenes|watch <秒>|load <名前> <秒>}" >&2; exit 2 ;;
esac
echo "$OUT"
