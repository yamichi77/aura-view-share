#!/usr/bin/env bash
set -euo pipefail

export MSYS_NO_PATHCONV=1
export JAVA_HOME="${AURA_JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"
adb="${ADB:-${LOCALAPPDATA:?Set ADB or LOCALAPPDATA}/Android/Sdk/platform-tools/adb.exe}"
pkg=io.github.yamichi77.auraviewshare
files="/sdcard/Android/data/$pkg/files"

cd "$(dirname "$0")/.."

usage() {
    echo '使い方: bash scripts/t1-device.sh {install|start [size] [fps] [quality]|stop|status|pull}' >&2
    exit 2
}

check_device() {
    local model
    model=$("$adb" shell getprop ro.product.model | tr -d '\r')
    if [[ $model != 'Android XR Puck' ]]; then
        echo 'Android XR Puck を adb で選択してください（端末が複数ある場合は ANDROID_SERIAL を指定）。' >&2
        exit 1
    fi
}

install_apk() (
    ./gradlew assembleDebug
    local apk=app/build/outputs/apk/debug/app-debug.apk
    if "$adb" install -r "$apk"; then
        return 0
    fi

    echo 'adb install -r に失敗。APK を転送して pm install -r を実行します。' >&2
    local remote="/data/local/tmp/aura-view-share-t1-$$.apk"
    local host_hash device_hash
    trap '"$adb" shell rm -f "$remote" >/dev/null 2>&1 || true' EXIT
    "$adb" push "$apk" "$remote"
    host_hash=$(md5sum "$apk" | cut -d ' ' -f 1)
    device_hash=$("$adb" shell md5sum "$remote" | tr -d '\r' | cut -d ' ' -f 1)
    if [[ $host_hash != "$device_hash" ]]; then
        echo '端末に転送した APK の MD5 が一致しません。' >&2
        return 1
    fi
    "$adb" shell pm install -r "$remote"
)

status() {
    local pid thermal power
    "$adb" shell dumpsys media_projection
    pid=$("$adb" shell pidof -s "$pkg" | tr -d '\r') || pid=
    if [[ $pid =~ ^[0-9]+$ ]]; then
        "$adb" shell top -b -n 1 -p "$pid"
    else
        echo 'AURA View Share のプロセスは停止中'
    fi
    thermal=$("$adb" shell dumpsys thermalservice)
    grep -Ei 'thermal (status|hal)|Temperature\{|mStatus|headroom' <<<"$thermal" || echo '温度情報なし'
    power=$("$adb" shell dumpsys power)
    grep -E 'mWakefulness=|mLastSleepReason=' <<<"$power"
}

pull_results() {
    local out
    out=$(mktemp -d "build/t1/$(date +%Y%m%d-%H%M%S)-XXXXXX")
    "$adb" pull "$files/probe-log.txt" "$out/probe-log.txt"
    if "$adb" shell test -d "$files/frames"; then
        mkdir "$out/frames"
        "$adb" pull "$files/frames/." "$out/frames"
    else
        echo '端末の frames/ はまだありません'
    fi
    echo "$out"
}

command=${1:-}
case "$command" in
    start)
        (( $# <= 4 )) || usage
        size=${2:-960x600}
        fps=${3:-15}
        quality=${4:-70}
        case "$size" in 960x600|1280x800|1920x1200) ;; *) usage ;; esac
        case "$fps" in 5|10|15|30) ;; *) usage ;; esac
        case "$quality" in 50|70|85) ;; *) usage ;; esac
        ;;
    install|stop|status|pull) (( $# == 1 )) || usage ;;
    *) usage ;;
esac
check_device

case "$command" in
    install) install_apk ;;
    start)
        "$adb" shell am start -n "$pkg/.MainActivity" --es size "$size" --ei fps "$fps" \
            --ei quality "$quality" --ez autostart true
        ;;
    stop) "$adb" shell am start -n "$pkg/.MainActivity" --ez stop true ;;
    status) status ;;
    pull) mkdir -p build/t1; pull_results ;;
esac
