# AGENTS.md — Exit Interview

<!-- 共通ルール（消さない） -->
> **共通ルール：** 作業の前に、Ksan1333 の全プロジェクト共通のルール（非公開リポジトリ `Ksan1333/AgentRules` の `AGENTS.md`）を読み、それに従うこと。この PC では `%USERPROFILE%\Documents\Claude\AgentRules\AGENTS.md`、ない環境では `gh api repos/Ksan1333/AgentRules/contents/AGENTS.md -H "Accept: application/vnd.github.raw"` で読める。特に、GitHub Actions は使わない（ワークフローを作らない・動かさない。テストとビルドはこの PC で行う）。Release（`gh release create`）はユーザーが実行し、エージェントは実行しない。このファイルには、このプロジェクトだけの決まりを書く。

## このプロジェクトだけの決まり

- 持ち主が自分で遊ぶゲーム。`spoiler/` の中身、`[spoiler]` で始まるコミットの差分、`tools/verify.sh` が失敗したときの出力を、持ち主に見せない（返答・報告・コミットメッセージに書かない）。
- `app/src/main/assets/server.txt` は空のままにする（リポジトリが公開のため。サーバーの URL を書かない・コミットしない）。
- 配布用の APK には、サーバーのアドレス（鍵なし）をリポジトリ直下の `server-base.txt`（コミットしない。控えは `Documents\Claude\.exitinterview\server-base.txt`）から入れる。2 人は「遊ぶ」で同じ合言葉を入れてつながる（アプリが合言葉を `ServerAddress.roomCodeOf` で部屋の番号にし、サーバーの `meet` が探すか作る）。部屋の番号の作り方は変えない（変えると遊んでいる途中の 2 人が分かれる）。
- 部屋サーバーの置き場所は東京（ap-northeast-1）。2026-11-29 に AWS アカウントを作り直したとき、シドニーから変えた（前のアカウントは東京に置けない形式で、閉じたのでシドニーのサーバーはもうない）。`server/deploy.sh`・`remove.sh` は環境のリージョンに従わず東京を使う（ほかは `EI_REGION`）。新しいアカウントでの手順（KsanHub の「AWS の鍵を設定」で鍵を作る → 「AWS に配置」（2026-11-29 から初回もできる）→ `server-base.txt` を新しいアドレスに → 新しい APK）は README の「東京へ移す」。
- 話ごとに、ステージ（第1話 `stage.pack`・第2話 `stage2.pack`）と部屋のモード（`main`・`test`／`main2`・`test2`）を分ける。モードは部屋の番号の作り方に入っているので、名前を変えない。話を足すときは `GameApp.kt` の `EPISODES` に足す。
- 配布用の APK の作り方は README の「配布用の APK」。署名の鍵は `Documents\Claude\.exitinterview\exitinterview-release.jks`（唯一の鍵。作り直さない・消さない・コミットしない）。同じフォルダーの `signing.properties`・`server-base.txt` と、`local.properties`（`sdk.dir=C:/Users/Ninji/AppData/Local/Android/Sdk` の 1 行）をリポジトリ直下に置いてから `.\gradlew.bat distApk`。
- アプリ自身の更新の確認（設定の「更新を確認」。0.2.0 から）は、押したときだけ行う（起動時・定期的には確かめない）。このリポジトリの最新の Release のタグ（`v<版>`）と添付の `.apk` を見るので、添付は APK 1 つだけにし、タグは `appVersion` と同じにする。取った APK は GitHub の SHA-256（出ていない Release からは更新しない）・パッケージ名・版・署名（Android 9 以上）を確かめてから Android のインストールの画面に渡す（`app/Updater.kt`）。「この提供元のアプリを許可」の設定はアプリから開かず、インストールの画面の案内に任せる（Android 11 は許可を変えたときにアプリを閉じ、アプリの中の続きが消えるため）。
- コマンドラインのビルドは JDK 17〜21 で行う（`JAVA_HOME` を `%USERPROFILE%\.jdks\corretto-17.0.12` などにする）。Android Studio 付属の JBR は JDK 25 で、Gradle 8.10.2 が動かない（エラーは「What went wrong: 25.0.4」とだけ出る）。
