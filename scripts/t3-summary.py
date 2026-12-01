"""Summarize the files collected by t3-soak.sh."""

import json
import re
import sys
from pathlib import Path
from statistics import mean, median

XR = "/perfmetrics_android/"


def number(value, digits=2):
    return "n/a" if value is None else f"{value:.{digits}f}"


def stat(rows, key, aggregate=mean):
    values = [row[key] for row in rows if row.get(key) is not None]
    return aggregate(values) if values else None


def xr_metric(row, path, field="float"):
    return row.get("xr_performance_metrics", {}).get(XR + path, {}).get(field)


def game_summary(paths):
    windows = []
    dropped = None
    for path in paths:
        previous = None
        with path.open(encoding="utf-8") as session:
            for line in session:
                try:
                    row = json.loads(line)
                except json.JSONDecodeError:
                    # Force-stopping the game can leave a partial line at the end.
                    if not line.endswith("\n"):
                        break
                    raise
                if row["type"] == "stats":
                    windows.append(row)
                elif row.get("name") != "xr_metrics_baseline":
                    continue
                count = xr_metric(row, "compositor/dropped_frame_count", "uint")
                if count is not None:
                    # Android XR exposes a cumulative counter, which can reset across sessions.
                    if row["type"] == "stats" and previous is not None and count >= previous:
                        dropped = (dropped or 0) + count - previous
                    previous = count

    intervals = [ms for row in windows for ms in row.get("frame_intervals_ms", [])]
    frame_ms = median(intervals) if intervals else stat(windows, "median_ms", median)
    late = stat(windows, "over_20_8_ms", sum)
    measured_seconds = stat(windows, "window_seconds", sum)
    game_fps = len(intervals) / measured_seconds if intervals and measured_seconds else None
    lines = [
        f"体験用のゲーム記録 {len(paths)} 本 / 統計 {len(windows)} 件 / 計測 {number(measured_seconds)} 秒",
        f"体験用のゲーム FPS {number(game_fps)} / フレーム間隔 中央値 {number(frame_ms)} ms / 20.8 ms 超 {number(late, 0)} 回",
        f"コンポジター 欠落フレーム {number(dropped, 0)} 回",
    ]
    for path, label, unit in (
        ("compositor/frames_per_second", "コンポジター FPS", "fps"),
        ("compositor/gpu_frametime", "コンポジター GPU 時間", "ms"),
        ("device/cpu_utilization_average", "端末全体 CPU", "%"),
        ("device/gpu_utilization", "端末全体 GPU", "%"),
    ):
        values = [value for row in windows if (value := xr_metric(row, path)) is not None]
        average = mean(values) if values else None
        minimum = min(values, default=None)
        lines.append(f"{label} 平均 {number(average)} {unit} / 最小 {number(minimum)} {unit}")
    return lines, bool(windows)


def stream_summary(samples, page_id):
    stats = []
    delays = []
    for sample in samples:
        path = sample / "stats.json"
        if not path.exists() or not path.stat().st_size:
            continue
        row = json.loads(path.read_text(encoding="utf-8"))
        stats.append(row)
        delays.extend(viewer for viewer in row["displayDelays"] if viewer["pageId"] == page_id)
    lines = [f"配信統計 {len(stats)} / {len(samples)} 件（30 秒ごとの取得値）"]
    for key, label, unit in (
        ("cpuPercent", "配信アプリ CPU（1 コア = 100%）", "%"),
        ("cpuFrequencyMhz", "CPU クロック", "MHz"),
        ("bitmapMsAvg", "Bitmap 時間", "ms"),
        ("jpegMsAvg", "JPEG 時間", "ms"),
        ("jpegFps", "JPEG FPS", "fps"),
        ("sentKbps", "送信データ量", "kbps"),
    ):
        lines.append(f"{label} 平均 {number(stat(stats, key))} {unit}")
    lines.append(
        f"PC 視聴の遅れ（10 秒窓の値を採取） p50 の中央値 {number(stat(delays, 'p50Ms', median))} ms"
        f" / p95 の中央値 {number(stat(delays, 'p95Ms', median))} ms"
    )
    return lines, bool(stats)


def thermal_summary(samples):
    lines = ["温度の推移"]
    for sample in samples:
        at = (sample / "time.txt").read_text(encoding="utf-8").strip()
        thermal = (sample / "thermal.txt").read_text(encoding="utf-8")
        status = re.search(r"Thermal Status:\s*(\d+)", thermal)
        sensors = {}
        for value, name in re.findall(r"Temperature\{mValue=([^,]+), [^}]*?mName=([^,]+),", thermal):
            sensors.setdefault(name, value)
        temperatures = " / ".join(f"{name} {sensors.get(name, 'n/a')} °C" for name in (
            "frame_temp_ntc0", "CPU0", "sys-therm-7",
        ))
        lines.append(f"{at} (+{int(sample.name)} 秒) 状態 {status[1] if status else 'n/a'} / {temperatures}")
    return lines


def main():
    directory, mode, *viewer = sys.argv[1:]
    out = Path(directory)
    samples = sorted((out / "samples").iterdir())
    game, has_game_stats = game_summary(sorted((out / "game-logs").glob("session-*.jsonl")))
    lines = [f"T3 {mode}", "", *game, ""]
    has_stream_stats = True
    if mode == "stream":
        stream, has_stream_stats = stream_summary(samples, viewer[0])
        lines.extend([*stream, ""])
    lines.extend(thermal_summary(samples))
    (out / "summary.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    if not has_game_stats:
        sys.exit(f"体験用のゲームの測定値がありません。装着状態と {out}/game-logs を確認してください。")
    if not has_stream_stats:
        sys.exit(f"配信の統計を取得できませんでした。{out}/samples を確認してください。")


if __name__ == "__main__":
    main()
