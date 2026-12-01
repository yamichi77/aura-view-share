# タスク指示書（Sol 向け）

オーケストレーター（Opus）が書き、実装担当の Sol（Codex CLI）が実行する。1 ファイル = 1 タスク。

## すべてのタスクに共通するルール

### 最初に読むもの

- [AGENTS.md](../../AGENTS.md): 守るべきルール（必読）
- [PLAN.md](../PLAN.md): 計画全体
- [device-capabilities.md](../device-capabilities.md): 実機で分かっていること

### やってはいけないこと

- `git commit` と `git push` をしない。コミットはオーケストレーターがレビュー後に行う
- PLAN.md の決定事項を勝手に変えない。迷ったら最終報告に「未決」として書く
- ドキュメントに書かれていない挙動を推測で決めない
- 取った画面の画像・動画・ログを `build/` の外に置かない（実景が写る）
- 端末の設定（appops、権限の付与、Wi-Fi など）を変えない。必要なら最終報告に書く

### この PC の環境

- PATH 上の `java` は Java 8。Gradle を使うときは必ず `JAVA_HOME` を Android Studio 同梱の JDK 21 に向ける
  - Git Bash: `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`
  - PowerShell: `$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'`
- Android SDK: `%LOCALAPPDATA%\Android\Sdk`。`local.properties` に `sdk.dir` を書いてよい（.gitignore 済み）
- adb: `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`
- Git Bash で adb を使うときは `export MSYS_NO_PATHCONV=1` を付ける（`/data/local/tmp/...` が Windows のパスに書き換えられるため）
- 参考になる既存プロジェクト（読むだけ。書き換えない）: `../aura-walk-info`（Gradle の構成、wrapper、`scripts/device-check.sh`）
- ffmpeg と ffprobe は PATH にある

### 実機

- XREAL AURA（Android XR Puck、Android 14）。**ワイヤレスデバッグ**で接続している（`adb devices` で `model:Android_XR_Puck`）
- グラスを外していると `mWakefulness=Asleep`、`mLastSleepReason=xr_doff` で、画面は OFF。ユーザーが付けるまで、画面に関わる確認はできない
- MediaProjection の許可ダイアログは、グラスを付けたユーザーにしか押せない
- ユーザーにしか確かめられないことは、最終報告の「ユーザーに確認してほしいこと」に、手順と所要時間を付けて書く

### 確認は自動で行う

- 純粋なロジックは JVM の単体テスト（`./gradlew testDebugUnitTest`）
- サーバーのルートは JVM のテストで確かめる（Ktor の `testApplication` など）
- 実機では、ビルド・インストール・起動・クラッシュしないことまでを adb で確かめる

### 最終報告の形式（最後のメッセージに必ず含める）

1. やったこと（変更・追加したファイルの一覧）
2. 実行したコマンドと結果（`assembleDebug`、`testDebugUnitTest`、`adb install` など。失敗したものも書く）
3. 受け入れ条件ごとの達成状況
4. 指示書から外れた判断、推測で決めたこと、未決事項
5. ユーザーに確認してほしいこと
