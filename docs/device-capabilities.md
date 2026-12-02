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

## T1 装着しての確認（2026-12-01 夜）

記録: `build/t1/`（コミットしない）。プローブ 0.1.0、ワイヤレスデバッグ（自宅の Wi-Fi）、パート C だけスマホのテザリング。

### U1〜U3: MediaProjection で何が写るか

- **T0 の screenrecord と同じ映像が取れた。** カメラの実景の上に仮想の表示が重なった 1 枚。ホーム、aura-3d-maps（ジオラマ）、体験用のゲーム（案内の文字）、クイック設定のすべてが写った
- 許可した直後に `onCapturedContentResize 1920x1200` と `onCapturedContentVisibilityChanged visible=true` が来る。取れる元の大きさは 1920×1200
- アプリから見た `DisplayManager.getDisplays()`（装着中）: `0:HDMI画面 3840x1200`（グラス。左右の目の並び）、`1:内蔵スクリーン 1920x1200`、`64:`（自分の VirtualDisplay）。MediaProjection が写すのは片目分の 1920×1200 の合成画面で、3840×1200 の左右並びではない

### U4: グラスを外して付け直す

- 外すと `SCREEN_OFF`、コマが止まる（入力 0fps）。**`onStop` は来ず、配信もサーバーも続く**
- 付け直すと `SCREEN_ON`、約 4 秒後に `onCapturedContentResize 1920x1200` と `visible=true` が来て、許可し直さずに 15fps で再開した（10 秒外した場合）
- 2026-12-02 追加: 開発者向けオプションの「スリープモードにしない」（`stay_on_while_plugged_in=15`）をオンにして充電器につなぐと、外しても眠らない。logcat は `XR Doff detected` のあとに `Ignoring Doff event due to StayOn flag is set`。外している間、logcat には `XrServiceHelperService: PowerManager still interactive.` が 1 秒ごとに出る
- この設定で配信しながら 22 秒外して付け直した: **配信は止まらず**、外している間もカメラの映像（グラスの前にある物）がそのまま流れた（入力 36fps、JPEG 47〜60KB）。付け直したあとも続き、ロック画面も出なかった。`SCREEN_OFF` が来ないので、ページに「グラスが外されています」は出ない
- `adb shell screencap -d <display 0>` は、この日は装着中もステータスバー以外が黒だった（T0 では写った）。同じときの MediaProjection の配信には実景が写っていたので、screencap の黒は配信が黒いことを意味しない。前面のアクティビティは装着中も外したあとも `SysUiVisibilityBarrier`（`home-space-vis-barrier`）で、これも黒の理由ではなかった
- 2026-12-02 追加: 装着センサーへの注入は使えなかった。この AURA は `user` ビルド（`ro.debuggable=0`、`release-keys`）で、`dumpsys sensorservice hal_bypass_replay_data_injection android` は `INVALID_OPERATION` で断られ（Mode は NORMAL のまま）、`cmd XrServiceHelperService offbody false` は `Error: Enable Data Injection mode first.` だった。頭の追跡に使うグラスの IMU（`main accelerometer/gyroscope data`）は、SensorService を通らない HAL の直接チャネルで読まれている

### 許可ダイアログ

- 1 回目の画面共有ダイアログが勝手に閉じた（`projection permission granted=false`）。ダイアログの中で小さなポップアップが開いて閉じた約 0.7 秒後に、`MediaProjectionPermissionActivity` が `clear-task-stack` で終了していた。原因は分からない。2 回目以降は許可できた
- `createConfigForDefaultDisplay()` を使っても、ダイアログは出る（省けない）

### JPEG の負荷（体験用のゲームを動かしながら、15fps・画質 70・見る人 1 人、各 3 分）

| | 960×600 | 1920×1200 |
| --- | --- | --- |
| 配信アプリの CPU（1 コア = 100%） | 平均 23% | 平均 62% |
| コマを Bitmap にする時間 | 3.3ms | 11.7ms |
| JPEG にする時間 | 6.9ms（最大 10ms） | 23.4ms（最大 26ms） |
| JPEG の大きさ | 66KB | 195KB |
| 送ったデータ量 | 7.8Mbps | 23Mbps |
| VirtualDisplay から届くコマ | 36fps | 31fps |
| 体験用のゲームのフレーム | 72fps、20.8ms 超え 0 | 72fps、20.8ms 超え 0 |
| コンポジターの GPU 時間 | 1.51ms | 1.63ms |
| 端末全体の CPU 使用率（平均） | 31.5% | 36.3% |

- 比較: T0 の体験用のゲーム（配信なし、16 秒）は、コンポジターの GPU 時間 0.77ms、端末全体の CPU 28%、GPU 使用率 25%（配信中は 32〜33%）
- 配信中はコンポジターの GPU 時間が約 2 倍になる（取るための合成画面を描くためと思われる）が、72Hz には影響しなかった
- 温度の状態は 0 のまま。グラスのフレームの温度（`frame_temp_ntc0`）は 56〜57℃
- ホーム画面だけのとき（没入型アプリなし）は、同じ 960×600 でも CPU 38%、JPEG 13ms と重く出た。CPU のクロックが低いためと思われる

### U5: テザリング（ユーザーの感想）

- スマホのブラウザで、テザリング経由で見られた。**960×600 では遅れはほとんど感じなかった**
- 解像度を上げると、少し不安定になった
- 端末の記録（テザリング中の接続とデータ量）は、ワイヤレスデバッグが戻ってから取り出す

### T1 のテザリング中の記録（あとで取り出したもの）

- スマホは iPhone（テザリングの親機 `172.20.10.1`）。AURA は `172.20.10.x` を受け取った（2 回とも同じ）
- 960×600 は 5〜13Mbps、1920×1200 は 22〜29Mbps を送っていた（MJPEG）
- 配信と体験用のゲームを 14 分ほど続けたところで、温度の状態が 0 → 1（LIGHT）になった

## T2 装着しての確認（2026-12-02 未明）

記録: `build/t1/20261202-0028*`、`build/t1/20261202-003038-*`（コミットしない）。WebSocket の配信（`/ws`）と新しいページ。

| 確かめたこと | 結果 |
| --- | --- |
| 自宅の Wi-Fi でスマホから見る | 動いた。遅れ（JPEG にしてから ack が戻るまで）は平均 50〜60ms、最大 0.2 秒ほど |
| グラスを外す・付け直す | ページが「グラスが外されています」になり、付け直すと約 2 秒で戻った（ユーザー確認） |
| AURA で停止 → 開始し直す | ページは「配信が止まりました」になり、サーバーが開いてから 0.6 秒でつながり直した。読み込み直しは不要（ユーザー確認） |
| 配信したままテザリングへ切り替え | 配信もサーバーも続いた。IP が変わるので、スマホでは新しい URL を開き直す必要がある |
| iPhone のテザリングで見る | 遅れは平均 73〜88ms（つないだ直後だけ最大 2.2 秒）。データ量 6〜8Mbps。ユーザーの感想は「Wi-Fi とあまり変わらない」 |
| 画面共有のダイアログ | 3 回とも普通に許可できた（勝手に閉じることは起きなかった） |

気づいたこと:

- 遅れの最大値は、グラスを外している間などに 18 秒といった外れ値になる。平均か p95 で見る
- 見ている人がいなくても JPEG を作り続けている（CPU 28〜35%）。見ている人が 1 人いると 48〜67%。どちらも T1 のバックグラウンド時（23%）より高く、操作画面を前に出していることや送信の負担が考えられる
- PC の内蔵ブラウザが隠れていると、描画が間引かれて fps が 3 まで落ちた（ack を描画のあとに返すため）。スマホのページを裏に回したときも、送る量が自然に減る

## T3 許可前の起動確認（2026-12-02）

- Android XR Puck（UXP4.261012.001.O5）に、ワイヤレス adb で T3 のデバッグ APK を上書きインストールした。非装着状態で MainActivity のコールド起動と Compose の画面生成が確認でき、起動後のクラッシュログは空だった。記録は `build/t3/smoke-20261202-003937/`。
- MediaProjection が停止している間は、`ws-viewer.mjs` と `t3-soak.sh 1 stream` が配信開始を案内して終了コード 1 で止まった。
- 装着と画面共有の許可が必要な色、CPU、72Hz、温度の比較は未確認。

## T4 最終受け入れ（2026-12-02 夜）

- 条件: 自宅の Wi-Fi、ワイヤレスデバッグ。AURA は AC 充電中で、開発者向けオプションの「スリープモードにしない」はオン。960×600・15fps・画質 70。配信は 23:13 に始めて 23:52 まで約 39 分、一度も止まらなかった
- 記録: `build/t4/`（色の確認、外して付け直したときのコマ）、`build/t3/soak-20261202-232121-stream/`（30 分の通し）、`build/t1/20261202-235330-Mjts5J/`（配信アプリのログ）。どれもコミットしない

### 色・見る人がいないとき・つないだ直後（T3 の変更）

- 色は正しい。青い水筒の領域の平均が R=30・G=52・B=119（`build/t4/color/08.jpg`）
- 見る人 0 人の間は `encoding=false`、`jpegFps=0`、配信アプリの CPU 7〜8%（T2 では見る人がいなくても 28〜35%）。入力は 36fps のまま届いている
- 見る人 0 人から PC でつなぐと、つないでから最初のコマまで 26〜61ms（3 回）。iPhone でもページを開いてすぐ映った（ユーザー確認）

### 30 分の通し（`t3-soak.sh 30 stream`、グラスは外して机に置いた状態）

| 項目 | 結果 |
| --- | --- |
| 体験用のゲーム | 72.00fps、フレーム間隔の中央値 13.89ms、20.8ms 超 0 回（統計 1788 件） |
| コンポジター | 平均 72.00fps・最小 72.00fps、欠落 0、GPU 時間 1.52ms |
| 端末全体 | CPU 32%、GPU 32% |
| 配信アプリ | CPU 26.6%（1 コア = 100%）、Bitmap 0.87ms、JPEG 6.74ms、14.6fps、7.2Mbps。統計 61/61 件取れた（落ちていない） |
| PC で見た遅れ | p50 の中央値 8ms、p95 の中央値 21ms |
| 温度 | 状態は +270 秒で 0 → 1（LIGHT）、最後まで 1。`frame_temp_ntc0` は 59〜60.3℃ で頭打ち |

- グラスを外していても、「スリープモードにしない」がオンなら体験用のゲームもコンポジターも 72Hz で動き続けた。ただし頭が動かないので、装着して使うときより描画は軽い可能性がある
- 72Hz を割らなかったので、baseline（配信なし）の比較はしていない

### 通知の「停止」

- ユーザーが AURA の通知の「停止」を押すと、23:52:51 に `capture stopped reason=操作による停止`、VirtualDisplay が外れ、FGS も終わった。サーバーは閉じた（PC からの接続は拒否）。iPhone のページも止まった（ユーザー確認）

## T5 操作画面の起動確認（2026-12-03）

- ワイヤレス adb で Android XR Puck にデバッグ APK を上書きインストールした。`am start -W` は `Status: ok`、`LaunchState: COLD`。logcat に MainActivity の表示と Compose の生成が記録され、確認期間のクラッシュバッファは空だった。
- `size`、`fps`、`quality` の extras で検証値（1280×800・10fps・画質 50）が反映された。`scripts/t1-device.sh start 960x600 15 70` でアプリ設定が元の値に戻り、MediaProjection の許可要求が出た。`scripts/t1-device.sh stop` で許可待ちを取り消し、最後の `dumpsys media_projection` は `null` だった。
- `cmd uimode night` は前後とも `Night mode: yes`。装着時の操作画面と起動時の見た目は目視未確認。ログは `build/t5/smoke-20261203-000745/`。

## T5c 操作画面の起動確認（2026-12-03）

- Android XR Puck にワイヤレス adb でデバッグ APK を上書きインストールした。`am start -W` は `Status: ok`、`LaunchState: COLD`。Compose の画面生成と起動 3 秒後のプロセスを確認し、確認期間のクラッシュログは空だった。
- `cmd uimode night` の読み取り結果は作業前後とも `Night mode: yes`。起動確認のログは `build/t5c/smoke-20261203-002129/`。
- ユーザーがグラスを付けて操作画面を見て、「良さそう」とのことだった（2026-12-03）
- `screenrecord` で撮ると、パネルは灰色の半透明の板に合成され、配色や文字は読めない。操作画面の見た目は `./gradlew testDebugUnitTest -PrecordOperatorSnapshots` で PC 上に PNG（`app/build/outputs/roborazzi/`）を描き出して確かめる
