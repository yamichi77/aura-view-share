#!/usr/bin/env bash
# AURA を装着して実行する。stream では先に画面共有を許可しておく。
# 体験用のゲーム（Godot の OpenXR。files/logs/session-*.jsonl に統計を書く）のパッケージ名を GAME_PACKAGE で渡す。
set -euo pipefail
export MSYS_NO_PATHCONV=1

fail() { echo "$*" >&2; exit 1; }

minutes=${1:-}
mode=${2:-stream}
if [[ ! $minutes =~ ^[1-9][0-9]*$ || $mode != stream && $mode != baseline || $# -gt 2 ]]; then
    echo '使い方: bash scripts/t3-soak.sh <分> [stream|baseline]' >&2
    exit 2
fi
duration=$((minutes * 60))
cd "$(dirname "$0")/.."
adb="${ADB:-${LOCALAPPDATA:?ADB または LOCALAPPDATA を設定してください}/Android/Sdk/platform-tools/adb.exe}"
pkg=io.github.yamichi77.auraviewshare
game="${GAME_PACKAGE:?体験用のゲームのパッケージ名を GAME_PACKAGE に入れてください}"
a() { "$adb" "$@"; }

model=$(a shell getprop ro.product.model | tr -d '\r') || fail 'adb で AURA に接続できません。'
[[ $model == 'Android XR Puck' ]] || fail 'Android XR Puck を adb で選択してください。'
projection=$(a shell dumpsys media_projection) || fail 'AURA の画面共有状態を取得できません。'
viewer_args=()
if [[ $mode == stream ]]; then
    [[ $projection == *"($pkg,"* ]] || fail 'AURA View Share が配信していません。装着して「配信開始」から画面全体を許可してください。'
    ipv4=$(a shell ip -4 addr show wlan0 | tr -d '\r' | awk '/inet / { split($2, address, "/"); print address[1]; exit }')
    [[ -n $ipv4 ]] || fail 'AURA の wlan0 に IPv4 アドレスがありません。'
    base="http://$ipv4:8080"
    curl -fsS --max-time 4 "$base/stats.json" > /dev/null ||
        fail "AURA の統計に接続できません ($base/stats.json)。配信状態と PC からの接続を確認してください。"
    node -e 'process.exit(typeof WebSocket === "function" ? 0 : 1)' ||
        fail 'stream の計測には組み込み WebSocket のある Node.js 24 が必要です。'
    page_id=$(node -p 'require("node:crypto").randomBytes(16).toString("hex")')
    viewer_args=("$page_id")
else
    grep -q '^[[:space:]]*null[[:space:]]*$' <<<"$projection" ||
        fail 'baseline を測る前に、AURA の画面共有を停止してください。'
fi
command -v python > /dev/null || fail '集計には Python 3 が必要です。'

list_game_sessions() {
    a shell "run-as $game sh -c 'if [ -d files/logs ]; then ls -1 files/logs; fi'" |
        tr -d '\r' | sort
}

out="build/t3/soak-$(date +%Y%m%d-%H%M%S)-$mode"
mkdir -p build/t3
mkdir "$out"
mkdir "$out/game-logs" "$out/samples"
list_game_sessions > "$out/game-sessions-before.txt" ||
    fail '体験用のゲームのログを読めません。run-as が使えるデバッグ版が必要です。'

viewer_pid=
game_started=0
cleanup() {
    if [[ -n $viewer_pid ]]; then
        kill "$viewer_pid" 2>/dev/null || true
        wait "$viewer_pid" 2>/dev/null || true
    fi
    if (( game_started )); then a shell am force-stop "$game" > /dev/null || true; fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

game_started=1
a shell am start -S -W -n "$game/com.godot.game.GodotAppLauncher" > "$out/game-start.txt" 2>&1 &&
    grep -q '^Status: ok' "$out/game-start.txt" ||
    fail "体験用のゲームを起動できませんでした。$out/game-start.txt を確認してください。"
if [[ $mode == stream ]]; then
    node scripts/ws-viewer.mjs "ws://$ipv4:8080/ws?page=$page_id" "$duration" > "$out/viewer.log" 2>&1 &
    viewer_pid=$!
fi

sample() {
    local slot
    printf -v slot '%s/samples/%06d' "$out" "$1"
    mkdir "$slot"
    date -Iseconds > "$slot/time.txt"
    if [[ $mode == stream ]]; then
        curl -fsS --max-time 4 "$base/stats.json" > "$slot/stats.json" 2>"$slot/stats-error.txt" ||
            echo "統計を取得できませんでした ($slot)" >&2
    fi
    # The second top snapshot covers a one-second interval.
    a shell top -b -n 2 -d 1 -o PID,%CPU,RES,CMDLINE | tr -d '\r' |
        awk -v pkg="$pkg" -v game="$game" '
            /^ *PID / { rows = $0 "\n"; next }
            index($0, pkg) || index($0, game) || /surfaceflinger|systemui/ { rows = rows $0 "\n" }
            END { printf "%s", rows }
        ' > "$slot/top.txt"
    a shell dumpsys thermalservice > "$slot/thermal.txt"
    echo "$1 秒 / $duration 秒"
}

echo "計測開始 ($mode、$minutes 分)  $out"
start=$SECONDS
for (( at=0; at<=duration; at+=30 )); do
    remaining=$((start + at - SECONDS))
    if (( remaining > 0 )); then sleep "$remaining"; fi
    if [[ -n $viewer_pid && $at -lt $duration ]] && ! kill -0 "$viewer_pid" 2>/dev/null; then
        cat "$out/viewer.log" >&2
        fail "WebSocket の受信が止まりました。$out/viewer.log を確認してください。"
    fi
    sample "$at"
done

a shell am force-stop "$game"
game_started=0
list_game_sessions > "$out/game-sessions-after.txt"
while IFS= read -r name; do
    [[ $name =~ ^session-[a-zA-Z0-9._-]+\.jsonl$ ]] || continue
    a exec-out run-as "$game" cat "files/logs/$name" > "$out/game-logs/$name"
done < <(comm -13 "$out/game-sessions-before.txt" "$out/game-sessions-after.txt")

viewer_ok=1
if [[ -n $viewer_pid ]]; then
    wait "$viewer_pid" || viewer_ok=0
    viewer_pid=
fi
python -I scripts/t3-summary.py "$out" "$mode" "${viewer_args[@]}"
echo "$out/summary.txt"
(( viewer_ok )) || fail "WebSocket の受信に失敗しました。$out/viewer.log を確認してください。"
