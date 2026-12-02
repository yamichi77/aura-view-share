# AURA View Share

XREAL AURA を誰かに体験してもらっている間、体験者がグラスで見ている画面を、テザリング元のスマホのブラウザで見るためのアプリ。

- AURA の中で画面を取り（MediaProjection）、AURA の中のサーバーから JPEG で配信する。スマホにアプリは要らない
- 映像には、AURA のカメラで撮った実景と、その上に重なった仮想の表示が入る（体験者が見ている物がほぼそのまま見える）
- 初期値は 960×600・15fps。iPhone のテザリングで遅れは 0.1 秒前後

## 体験会での使い方

1. スマホのテザリングをオンにして、AURA をつなぐ
2. AURA で **AURA View Share** を開き、「配信開始」を押す。画面共有のダイアログで「開始」を押す
   - ダイアログが勝手に閉じることがある。そのときはもう一度「配信開始」を押す
3. 操作画面に出る URL をスマホのブラウザで開く
   - iPhone のテザリングでは、URL は `http://172.20.10.x:8080/` の形になる。つなぎ直しても同じ番号になることが多かったので、ブックマークしておくと早い
   - 画面をタップすると、左上の状態の表示を隠したり出したりできる
4. AURA を体験者に渡す。外している間の見え方は、開発者向けオプションの「スリープモードにしない」で変わる
   - オン（おすすめ。充電中だけ効くので、AURA を電源につないでおく）: 外しても AURA は眠らず、配信も止まらない。外している間はカメラの前にある物が映る。付け直してもロック画面は出ない
   - オフ: 外すと AURA が眠り、ページは「グラスが外されています」になる。付けると自動で戻る
5. 終わったら、AURA View Share の「停止」か、通知の「停止」で止める。ページは「配信が止まりました」になる。次に「配信開始」すると、ページは読み込み直さなくても戻る

### 気をつけること

- **実景が映る。** 体験者の周りの人や PC の画面もスマホに映る。体験者には「スマホで画面を見ている」と伝える
- 通知も映るので、配信中はサイレントモードにしておく
- 画面キャプチャを禁止しているアプリ（`FLAG_SECURE`）は黒い四角になる
- 公衆 Wi-Fi につないだまま配信しない（PIN などの制限は付けていない。同じネットワークの人なら誰でも見られる）
- 1920×1200 はデータ量が多く（約 23Mbps）、テザリングでは不安定になりやすい。普段は 960×600 のまま使う（「詳細設定」で変えられる）
- http のページなので、スマホの画面が自動で消えるのは止められない。見続けるときはスマホの自動ロックを長めにする
- テザリングと自宅の Wi-Fi を切り替えると AURA の IP が変わる。スマホでは新しい URL を開き直す

## 開発

- 計画: [docs/PLAN.md](docs/PLAN.md)、実機で分かったこと: [docs/device-capabilities.md](docs/device-capabilities.md)、最終受け入れ: [docs/acceptance.md](docs/acceptance.md)
- ビルドとテスト（PATH の java は 8 なので JDK 21 を指定する）:

  ```bash
  export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
  ./gradlew assembleDebug testDebugUnitTest
  ```

- 操作画面の見た目の確認: `./gradlew testDebugUnitTest -PrecordOperatorSnapshots` で、ダーク・ライトと状態ごとの PNG が `app/build/outputs/roborazzi/` にできる
- 実機（ワイヤレスデバッグ）: `bash scripts/t1-device.sh install|start|stop|status|pull`
- 通しの計測: `GAME_PACKAGE=<体験用のゲームのパッケージ> bash scripts/t3-soak.sh <分> stream|baseline`（体験用のゲームを動かしながら測る。PC が `scripts/ws-viewer.mjs` で見る人の代わりになる）
  - 体験用のゲームは、Godot の OpenXR で作った没入型のゲーム。`run-as` で `files/logs/session-*.jsonl` の統計を読むので、デバッグ版を入れておく
- 配信のパス: `/`（見る側のページ）、`/ws`（WebSocket）、`/stream.mjpg`、`/latest.jpg`、`/stats.json`、`/probe`（T1 の確認ページ）

## 秘密情報と個人情報

- 署名鍵などは `local.properties` などの `.gitignore` 済みのファイルに置く
- コミット前に [betterleaks](https://github.com/betterleaks/betterleaks) が pre-commit フックで差分を検査する。初回だけ `pre-commit install` を実行する。push と pull request では、GitHub Actions が全履歴を検査する
- 取った画像・動画・ログには、AURA のカメラで撮った実景（部屋、人、PC の画面）が入る。`build/` の下に置き、コミットしない

## ライセンス

[MIT License](LICENSE)
