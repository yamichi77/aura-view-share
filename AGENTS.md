# AGENTS.md

XREAL AURA（Android XR の有線 XR グラス）の画面を、テザリング元のスマホのブラウザで見るためのアプリ。AURA の中で MediaProjection で画面を取り、AURA の中のサーバーから配信する。

## 進め方

- ユーザーとのやり取りは日本語で行う
- 計画は [docs/PLAN.md](docs/PLAN.md) を正とする。タスクの順番と受け入れ条件もそこにある
- オーケストレーターは Opus、実装は Sol（Codex CLI）。指示書は [docs/tasks/](docs/tasks/)
- 実機で分かったことは [docs/device-capabilities.md](docs/device-capabilities.md) に記録する。ドキュメントに無い挙動は推測で決めず、実機で確かめる

## 技術

- Kotlin / Jetpack Compose、単一モジュール。操作画面は普通の 2D の Activity（XR SDK は使わない）
- minSdk 34、compileSdk 36。AGP 9.0.1、Kotlin 2.2.10、Gradle 9.2.1（ほかの AURA プロジェクトに揃える）
- 依存のバージョンは `gradle/libs.versions.toml` で固定する

## 映像と個人情報

- 取った画面には、AURA のカメラで撮った実景（部屋、人、PC の画面）が入る
- 取った画像・動画・ログは `build/` の下に置く。コミットしない
- 秘密情報（署名鍵など）は `local.properties` などの .gitignore 済みのファイルに置く
