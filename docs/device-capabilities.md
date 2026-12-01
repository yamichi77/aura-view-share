# AURA の実機で分かったこと

## T0 装着中の録画テスト（2026-12-01）

- **端末** Android XR Puck、Android 14（API 34）、ビルド UXP4.261012.001.O5、セキュリティパッチ 2026-08-05
- **接続** ワイヤレスデバッグ（自宅の Wi-Fi）
- **手順** `scripts/t0-capture.sh`。装着してロックを解除したあと、5 つの場面で `screencap` と `screenrecord --time-limit 5` を撮った
- **記録** `build/t0/20261201-232509/`（コミットしない。部屋や PC の画面が写っている）

### ディスプレイ

| 状態 | SurfaceFlinger のディスプレイ |
| --- | --- |
| 非装着（Asleep、`xr_doff`） | HWC display 0 だけ（内蔵スクリーン、1920×1200、state OFF） |
| 装着中 | HWC display 0 と HWC display 1（`XREAL 1 Ultra`、port 18） |

- 装着中の display 0 は 1920×1200 @72fps、layerStack 0。`screenrecord` は display 0 を録る
- 装着中に `screencap` を display ID なしで呼ぶと、標準出力の先頭に「Multiple displays were found」の警告が付き、PNG が壊れる。`-d <display id>` を付けるか、先頭を取り除く

### 写ったもの

| 場面 | 結果 |
| --- | --- |
| ホーム（`SysUiHomeActivity`） | 写った |
| `FLAG_SECURE` を付けた 2D アプリ（full-space-managed） | **パネルが黒い四角になった。** ウィンドウに `FLAG_SECURE` が付いているため |
| aura-3d-maps（Jetpack XR の没入型、full-space-managed） | 写った。ジオラマ、文字、ボタン、すべて読める |
| 体験用のゲーム（Godot の OpenXR、full-space-unmanaged） | 写った。案内の文字が読める |
| クイック設定（システム UI） | 写った |

- **映像には、カメラで撮った実景が入る。** 仮想の表示は、その上に重ねて合成されている。体験者が見ている物（実景と仮想の表示）が、ほぼそのまま 1 枚の映像になる
- 映像は片目分の 1 枚（1920×1200）。左右の目の並びではない
- `screenrecord` は 5 秒で 179〜180 コマ（約 36fps。画面が変わったコマだけ）
- クイック設定にある項目: インターネット、Bluetooth、スクリーンレコード、スクリーンショット、トラベルモード、サイレントモード、夜間モード、ワイヤレスデバッグ、中心を再設定。キャストや画面共有の項目は見当たらない
- 960×600 に縮小しても、aura-3d-maps の地名や座標の文字は読める。JPEG（ffmpeg `-q:v 5`）で 1 コマ約 117KB。実景が入るので、仮想の表示だけのときより大きい。15fps で約 14Mbps

### 分かったことの意味

- `screenrecord` も MediaProjection も、display 0 を写す仮想ディスプレイを作る（どちらも secure ではない仮想ディスプレイ）。なので MediaProjection でも同じ映像が取れる見込みが高い。T1 で確かめる
- `FLAG_SECURE` のアプリは配信でも黒くなる。映したいなら、そのアプリの側で `FLAG_SECURE` を外すか、外す設定を作る
- 実景が入るので、体験者の周りの人や画面も配信に映る

## T1 許可前の起動確認（2026-12-01）

- **端末** Android XR Puck、ビルド UXP4.261012.001.O5、ワイヤレスデバッグ接続。
- `scripts/t1-device.sh install` でデバッグ APK をインストールし、`adb shell am start` で操作画面を起動した。非装着で `mWakefulness=Asleep`、`mLastSleepReason=xr_doff` の間に、`dumpsys activity` で MainActivity の起動、logcat で Compose の画面生成を確認した。確認中のクラッシュログは空だった。
- `start` は初回の通知権限ダイアログを起動した。許可操作は装着確認時に行う。許可前の `dumpsys media_projection` は `null` で、端末内の TCP 8080 への接続は拒否された。
- `status` でプロセス、温度、スリープ状態を取得した。`pull` で端末のログと空の `frames/` を PC の `build/t1/` に取得した。

| 項目 | 実機の確認状況 |
| --- | --- |
| U1 — MediaProjection で実景と合成画面が写るか | 装着・許可後に確認 |
| U2 — 没入型アプリ、パネル、システム UI が写るか | 装着・許可後に確認 |
| U3 — MediaProjection の映像構成と寸法 | 装着・許可後に確認 |
| U4 — 脱着時の停止・復帰とコールバック | 装着・許可後に確認 |
| U5 — テザリング元スマホからの接続、Safari / Chrome での再生 | テザリングで確認 |
| JPEG の負荷 | 体験用のゲームを動かして 960×600 と 1920×1200 を 15fps・画質 70 で各 3 分計測する |
