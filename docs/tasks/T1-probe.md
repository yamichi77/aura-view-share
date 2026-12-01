# T1: プローブアプリ（MediaProjection とローカル配信の確認）

まず [README.md](README.md) の共通ルールを読むこと。

## 目的

PLAN.md の U1〜U5 と、JPEG の負荷を実機で確かめるための、最小の配信アプリを作る。T2 以降はこのコードを育てるので、使い捨てにせず、分けやすい形で書く。

T0 で分かっていること（[device-capabilities.md](../device-capabilities.md)）:

- 装着中、`screenrecord` は display 0（1920×1200、72fps）を録れる。映像は片目分 1 枚で、カメラの実景の上に仮想の表示が重なっている
- `FLAG_SECURE` のウィンドウは黒くなる
- 装着中はディスプレイが 2 つ（display 0 と `XREAL 1 Ultra`）

## プロジェクトの雛形

- パッケージ名と applicationId: `io.github.yamichi77.auraviewshare`。アプリ名「AURA View Share」
- `../aura-walk-info` と同じ構成にする: Gradle wrapper 9.2.1、AGP 9.0.1、Kotlin 2.2.10（AGP 9 の組み込み Kotlin ＋ `org.jetbrains.kotlin.plugin.compose`）、Compose BOM 2026.02.01、`gradle/libs.versions.toml`、`settings.gradle.kts`、`app/build.gradle.kts`
- XR の依存、Maps、secrets プラグインは入れない
- minSdk 34、compileSdk 36、targetSdk 36、Java 17
- HTTP サーバーは Ktor（`ktor-server-core`、`ktor-server-cio`、T2 で使う `ktor-server-websockets`）。Ktor 3 の安定版で、Android で動くものを選び、バージョンを固定する。ログの依存（slf4j）が要るなら、Android で警告やクラッシュが出ない形にする
- JVM テスト: JUnit 4、`ktor-server-test-host`、コルーチンのテスト

## 作るもの

### 1. 操作画面（`MainActivity`、Compose）

- 「配信開始」「停止」ボタン
- 設定（選択式。前回の値を覚える）: 大きさ 960×600 / 1280×800 / 1920×1200、上限 fps 5 / 10 / 15 / 30、JPEG の画質 50 / 70 / 85。初期値は 960×600、15fps、70
- 状態の表示（1 秒ごとに更新）:
  - 接続先の URL を大きな文字で。`http://<IPv4>:8080/` を、Wi-Fi などの全ての IPv4 アドレスについて並べる（ループバックは除く）
  - 配信の状態（停止中 / 許可待ち / 配信中 / 停止された理由）
  - 下の「統計」の主な値と、見ている人数
  - 直近の出来事（コールバック、画面の ON/OFF など）を新しい順に 5 件
- adb から操作できるようにする（`am start -n io.github.yamichi77.auraviewshare/.MainActivity` に extra を付ける）:
  - `--es size 960x600 --ei fps 15 --ei quality 70`: 設定を変える
  - `--ez autostart true`: 起動したらすぐ許可ダイアログを出す
  - `--ez stop true`: 配信を止める
- 通知の権限（`POST_NOTIFICATIONS`）は、初回の配信開始の前に求める

### 2. 画面の取得（フォアグラウンドサービス `CaptureService`）

Android 14 の決まりを守る:

- `MediaProjectionManager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())` で許可を求める（「1 つのアプリ」を選べないようにして、画面全体に限る）
- 許可が出たら、`foregroundServiceType="mediaProjection"` のサービスを `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` してから `getMediaProjection()` を呼ぶ
- `MediaProjection.Callback` を `createVirtualDisplay` より前に登録する。`onStop`、`onCapturedContentResize(w, h)`、`onCapturedContentVisibilityChanged(visible)` を全部ログに残す
- 許可 1 回につき `createVirtualDisplay` は 1 回だけ。`onStop` が来たら全部片付けて「停止された」と表示する（自動でやり直さない。やり直すには新しい許可が要る）
- `VirtualDisplay` は `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`、出力先は `ImageReader`（`RGBA_8888`、maxImages 2〜3）。大きさは設定の値
- 権限: `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PROJECTION`、`POST_NOTIFICATIONS`、`INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE`
- 通知に「停止」ボタンを付ける

### 3. JPEG にする

- `ImageReader` のコマを、上限 fps を超えないように間引いて JPEG にする。いつも最新のコマを使う（`acquireLatestImage`）
- **画面が止まってコマが来なくなっても、最後に届いたコマは必ず JPEG にして配信に出す**（間引いたまま古いコマが残らないようにする）
- `rowStride` の余白（`rowStride != width * pixelStride`）を正しく扱う。この変換は Android に依存しない関数にして、JVM でテストする
- 最新の JPEG を 1 枚だけ持つ（連番、作った時刻、バイト列）。古いものは捨てる
- JPEG 化は専用のスレッドで行い、メインスレッドを止めない

### 4. 配信（Ktor CIO、`0.0.0.0:8080`）

| パス | 内容 |
| --- | --- |
| `/` | 確認用のページ。`<img src="/stream.mjpg">` を画面いっぱいに出す（縦横比を保つ、背景は黒）。下に `/stats.json` を 1 秒ごとに読んで主な値を小さく出す。iPhone の Safari と Android の Chrome で動くこと |
| `/stream.mjpg` | `multipart/x-mixed-replace` の MJPEG。新しいコマができたときだけ送る。相手が遅いときは古いコマを飛ばし、送れなかった分を溜めない |
| `/latest.jpg` | 最新の 1 枚。まだ無ければ 503 |
| `/stats.json` | 下の統計を JSON で |

- 配信していない間（許可前、停止後）はサーバーを閉じる
- 接続と切断を、相手のアドレス付きでログに残す
- ルートの組み立ては Android に依存しない形にして、`testApplication` でテストする（`/`、`/latest.jpg` の 503 と 200、`/stats.json`、`/stream.mjpg` の最初の 1 パートの区切りとヘッダー）
- 確認用のページは T2 で WebSocket の本番ページに置き換える。今回は凝らなくてよい

### 5. 統計とログ

- ログはタグ `AuraViewProbe` で logcat に出し、同じ内容を `getExternalFilesDir(null)/probe-log.txt`（`/sdcard/Android/data/io.github.yamichi77.auraviewshare/files/`）にも追記する。行頭に時刻を付ける。**ワイヤレスデバッグが切れている間（テザリングに切り替えたとき）の記録も、あとで取り出せるようにするため**
- 5 秒ごとに 1 行、次を出す:
  - 届いたコマの fps、JPEG にしたコマの fps
  - コマを Bitmap にする時間と JPEG にする時間（平均と最大、ms）
  - JPEG の大きさ（平均、KB）と、送ったデータ量（kbps）
  - 平均の明るさ（間引いた画素の輝度の平均。真っ黒かどうかの判定用）
  - 自分のプロセスの CPU 使用率（`/proc/self/stat` の差分から。1 コア = 100%）
  - `PowerManager.getCurrentThermalStatus()` と `getThermalHeadroom(10)`、電池の温度
  - 見ている人数
- 出来事が起きたら、すぐ 1 行出す: 許可の結果、配信の開始と停止、MediaProjection のコールバック、`ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT`、ネットワークの変化（IPv4 アドレスの一覧）、配信先の接続と切断
- 開始時とコールバックのたびに、`DisplayManager.getDisplays()` の一覧（id、名前、大きさ、状態）もログに出す
- 見本のコマを保存する: 10 秒ごとに最新の JPEG を `files/frames/` に保存（最新 60 枚だけ残す）。出来事（コールバック、画面の ON/OFF）の直後のコマも、出来事の名前を付けて保存する
- CPU 使用率や fps の計算は Android に依存しない部分を分けて、JVM でテストする

### 6. 実機確認用のスクリプト `scripts/t1-device.sh`

Git Bash で動くこと（`MSYS_NO_PATHCONV=1`）。サブコマンド:

- `install`: `assembleDebug` してインストールする。`adb install -r` が失敗したら、`push` → `md5sum` で照合 → 端末の中で `pm install -r` に切り替える
- `start [size] [fps] [quality]`: extra を付けて起動し、許可ダイアログを出す（`autostart`）
- `stop`
- `status`: `dumpsys media_projection`、アプリのプロセスの `top -b -n 1` の行、`dumpsys thermalservice` の主な値、`dumpsys power` の `mWakefulness`
- `pull`: `probe-log.txt` と `frames/` を `build/t1/<日時>/` に取り出す

## 受け入れ条件

1. `./gradlew assembleDebug testDebugUnitTest` が通る
2. 上の JVM テスト（行の余白の変換、統計の計算、サーバーのルート）がある
3. 実機にインストールでき、起動して操作画面が出てクラッシュしない（グラスを外していて画面が OFF なら、`dumpsys activity` で起動したことと、logcat に例外が無いことで確かめる）
4. `scripts/t1-device.sh` の `install`、`start`（許可ダイアログが出るところまで）、`status`、`pull` が動く
5. 最終報告に、グラスを付けたユーザーと行う確認の手順案を書く（下の「実機確認」をもとに、所要時間つき）

許可ダイアログを押すこと、グラスを付けての確認は、あなたは行わない。

## 実機確認（オーケストレーターがユーザーと行う。参考）

1. 許可を出して配信を始め、ホーム、aura-3d-maps、体験用のゲーム、クイック設定で、T0 と同じ映像（実景入り）が取れるか
2. グラスを外して 10 秒待ち、付け直す。`onStop` が来るか、コマが止まるか、戻るか
3. AURA をスマホのテザリングにつなぎ、スマホのブラウザで `/` を開いて動いて見えるか
4. 960×600・15fps と 1920×1200・15fps で、体験用のゲームを動かしながら 3 分ずつ配信し、CPU、JPEG の時間、温度、データ量を比べる
5. `appops set io.github.yamichi77.auraviewshare PROJECT_MEDIA allow` で許可ダイアログが省けるか（ユーザーが試すと決めた場合だけ）
