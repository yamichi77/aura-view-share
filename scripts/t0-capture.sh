#!/usr/bin/env bash
# T0: 装着中に screenrecord / screencap が AURA の画面（XR の合成後）を写すかを確かめる。
# 使い方: GAME_PACKAGE=<体験用のゲームのパッケージ> SECURE_APP_ACTIVITY=<パッケージ/.Activity> bash scripts/t0-capture.sh
#   GAME_PACKAGE: Godot の OpenXR で作った没入型のゲーム。SECURE_APP_ACTIVITY: FLAG_SECURE を付けた 2D アプリ
# 出力: build/t0/<日時>/（PNG、MP4、切り出したコマ、log.txt）
set -u
export MSYS_NO_PATHCONV=1
: "${GAME_PACKAGE:?体験用のゲームのパッケージ名を GAME_PACKAGE に入れてください}"
: "${SECURE_APP_ACTIVITY:?FLAG_SECURE を付けた 2D アプリのアクティビティ（パッケージ/.Activity）を SECURE_APP_ACTIVITY に入れてください}"

ADB="${ADB:-$LOCALAPPDATA/Android/Sdk/platform-tools/adb.exe}"
OUT="build/t0/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
LOG="$OUT/log.txt"

log() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$LOG"; }
a() { "$ADB" "$@"; }

state() {
  local w k top
  w=$(a shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1)
  k=$(a shell dumpsys activity activities | grep -o 'mKeyguardShowing=[a-z]*' | head -1)
  top=$(a shell dumpsys activity activities | grep -m1 'topResumedActivity' | sed 's/^ *//')
  log "state: $w $k $top"
}

wait_ready() {
  # 装着して（Awake）、ロックが解除されるまで最長 180 秒待つ
  local i w k
  for i in $(seq 1 180); do
    w=$(a shell dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1)
    k=$(a shell dumpsys activity activities | grep -o 'mKeyguardShowing=[a-z]*' | head -1)
    if [ "$w" = "mWakefulness=Awake" ] && [ "$k" = "mKeyguardShowing=false" ]; then
      log "ready after ${i}s"
      return 0
    fi
    sleep 1
  done
  log "NOT READY: $w $k"
  return 1
}

capture() {
  local scene="$1"
  state
  # 装着中はディスプレイが 2 つあり、exec-out だと警告文が PNG の前に混ざるので、端末内に保存してから取り出す
  a shell screencap -p "/data/local/tmp/t0-$scene.png" >>"$LOG" 2>&1
  a pull "/data/local/tmp/t0-$scene.png" "$OUT/$scene-screencap.png" >>"$LOG" 2>&1
  a shell rm -f "/data/local/tmp/t0-$scene.png"
  log "$scene screencap bytes=$(wc -c < "$OUT/$scene-screencap.png")"

  log "$scene screenrecord start (5s)"
  a shell screenrecord --verbose --time-limit 5 "/data/local/tmp/t0-$scene.mp4" > "$OUT/$scene-screenrecord.txt" 2>&1
  log "$scene screenrecord exit=$? : $(tr '\r\n' '  ' < "$OUT/$scene-screenrecord.txt" | cut -c1-300)"
  a pull "/data/local/tmp/t0-$scene.mp4" "$OUT/$scene.mp4" >>"$LOG" 2>&1
  a shell rm -f "/data/local/tmp/t0-$scene.mp4"
  if [ -s "$OUT/$scene.mp4" ]; then
    log "$scene ffprobe: $(ffprobe -v error -select_streams v:0 -count_frames -show_entries stream=width,height,nb_read_frames,avg_frame_rate -of csv=p=0 "$OUT/$scene.mp4" 2>&1)"
    for t in 0.5 2.5 4.5; do
      ffmpeg -v error -y -ss "$t" -i "$OUT/$scene.mp4" -frames:v 1 "$OUT/$scene-rec-$t.png" 2>>"$LOG"
    done
  else
    log "$scene mp4 missing"
  fi
}

launch() {
  local comp="$1" wait="$2"
  a shell am start -S -W -n "$comp" >>"$LOG" 2>&1
  log "launched $comp, waiting ${wait}s"
  sleep "$wait"
}

log "T0 start. out=$OUT"
a shell getprop ro.build.fingerprint >>"$LOG"
wait_ready || exit 2
sleep 5

# 1. ホーム
a shell input keyevent KEYCODE_HOME
sleep 4
capture home

# 2. 2D アプリ（FLAG_SECURE 付き）
launch "$SECURE_APP_ACTIVITY" 8
capture secure2d
a shell input keyevent KEYCODE_HOME

# 3. Jetpack XR の没入型（aura-3d-maps）
launch io.github.yamichi77.aura3dmaps/.MainActivity 12
capture maps3d
a shell am force-stop io.github.yamichi77.aura3dmaps

# 4. OpenXR の没入型（体験用のゲーム、Godot）
launch "$GAME_PACKAGE/com.godot.game.GodotAppLauncher" 12
capture game
a shell am force-stop "$GAME_PACKAGE"

# 5. クイック設定（システム UI）
a shell input keyevent KEYCODE_HOME
sleep 2
a shell cmd statusbar expand-settings >>"$LOG" 2>&1
sleep 3
capture quicksettings
a shell cmd statusbar collapse >>"$LOG" 2>&1
a shell input keyevent KEYCODE_HOME

state
log "T0 done"
echo "$OUT"
