# T5b: 操作画面を PNG に描き出すテスト

まず [README.md](README.md) の共通ルールを読むこと。T5（[T5-ui.md](T5-ui.md)）で作った操作画面（`ui/OperatorScreen.kt`、`ui/OperatorDetails.kt`、`ui/theme/Theme.kt`）の続き。

## 背景

- 実機の `screencap` は黒くなり、`screenrecord` ではパネルが灰色の半透明に合成されて、配色や文字が読めない。見た目を確かめる手段が無い
- オーケストレーターが見た目をレビューできるように、JVM のテストで操作画面を PNG に描き出したい

## 作るもの

- Robolectric と Roborazzi（またはこれに相当する、JVM で Compose を PNG にできるもの）で、`OperatorScreen` を描き出すテストを足す。アプリ本体のコードには、テストのための分岐を入れない
  - 依存は `gradle/libs.versions.toml` でバージョンを固定し、`testImplementation` だけに入れる。AGP 9.0.1・Kotlin 2.2.10・Compose BOM 2026.02.01・compileSdk 36 で動く版を選ぶ。必要なら `testOptions.unitTests.isIncludeAndroidResources = true`
  - Robolectric のグラフィックスは NATIVE にする（実際に近い描画のため）
- 描き出す組み合わせ（ファイル名で区別する）:
  - テーマ: ダーク、ライト（`uiMode` の night を切り替える。`isSystemInDarkTheme()` が効くこと）
  - 幅: 600×900dp（1 列）、1000×700dp（2 列）
  - 状態: 停止中（アドレス 2 つ: `wlan0` と別のもの）、停止中で `stopReason` あり、許可待ち、配信中（見る人 2 人、統計とそれぞれの遅れが入っている）、アドレスなし
  - 詳細設定と診断を開いた状態も、配信中のときに 1 枚ずつ（開閉の初期値を引数で渡せるようにしてよい。既定は今どおり閉じた状態）
  - 全部で 15 枚前後でよい。多すぎるなら、ダークは全部、ライトは代表 3 枚に絞る
- 出力先は `app/build/outputs/roborazzi/` など `build/` の下（コミットしない）。PNG の比較（検証モード）は要らない。記録だけでよい
- `./gradlew testDebugUnitTest` の通常の実行で、今ある 17 件のテストが遅くなりすぎないようにする（描き出しは別のタスク名かフィルターで実行できるとよい。やり方は最終報告に書く）

## 受け入れ条件

1. `./gradlew assembleDebug testDebugUnitTest` が通る
2. 描き出しのコマンドを 1 つ実行すると、上の組み合わせの PNG ができる。最終報告に、コマンドと PNG のパスの一覧を書く
3. 操作画面の見た目は変えない（T5 のまま）。レビューはオーケストレーターが PNG で行う
