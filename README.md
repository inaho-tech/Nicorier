<p align="center">
  <img src="assets/nicorier-icon.svg" width="88" alt="Nicorier アプリアイコン">
</p>
<h1 align="center">Nicorier</h1>
<p align="center">
  <strong>ニコニコ動画の視聴・コメント・オフライン保存をまとめた Android アプリ</strong><br>
  動画を探し、コメントと一緒に楽しめる非公式クライアントです。
</p>
<p align="center">日本語 · <a href="README.en.md">English</a></p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&amp;logoColor=white" alt="Kotlin Compose">
  <img src="https://img.shields.io/badge/License-GPL--3.0-6339AC" alt="GPL-3.0">
</p>
<p align="center">
  <a href="https://github.com/inaho-tech/Nicorier/releases"><img src="https://img.shields.io/badge/Get%20it%20on-GitHub-181717?logo=github" alt="Get it on GitHub"></a>
</p>

## スクリーンショット

<table>
  <tr>
    <td align="center"><img src="screen-shot/Home.png" width="220" alt="ホームのランキング画面"><br><sub>ホーム・ランキング</sub></td>
    <td align="center"><img src="screen-shot/Search.png" width="220" alt="動画の検索画面"><br><sub>検索</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screen-shot/Video.png" width="220" alt="動画の再生画面"><br><sub>動画プレーヤー</sub></td>
    <td align="center"><img src="screen-shot/Library.png" width="220" alt="ライブラリ画面"><br><sub>ライブラリ</sub></td>
  </tr>
</table>

## Nicorier について

Nicorier はニコニコ動画の検索、視聴、コメント、ライブラリ管理をひとつにまとめた非公式 Android クライアントです。Jetpack Compose と Material 3 を使用し、ライトテーマとダークテーマに対応しています。

現在の開発版は **0.9.25**（ビルド 44）です。

## プライバシーを中心にした設計

- 視聴履歴、検索履歴、端末用プレイリスト、フォローは端末内に保存
- 視聴や検索にはニコニコのサービスを利用し、更新確認には GitHub Releases を利用
- ログインが必要な機能では、ニコニコの公式ログイン画面を利用

## 主な機能

### ランキングと検索

- ニコニコ動画の定番ランキング API が返す順位をジャンル別に表示。毎時・24時間・週間・月間・全期間から集計期間を選択
- ランキングの初期期間は24時間。設定で起動時の期間とジャンルを変更可能
- キーワード・タグ・動画IDで検索。検索候補と検索履歴に対応

### 動画とコメント

- 全画面、ミニプレーヤー、PiP、バックグラウンド再生
- 画質と再生速度の変更、再生リストの連続再生
- 再生位置に同期するコメント一覧と、流れるコメント
- ニコニコにログインして過去コメントを取得し、いいねを操作・閲覧
- 「コメント増量」の倍率は再生設定から整数で指定可能。初期倍率はアプリ設定で変更でき、増量モードではコメント取得処理の終了後に再生を開始

### ライブラリとオフライン保存

- プレイリスト、視聴履歴、フォロー中のチャンネルを管理
- 動画と一緒にサムネイルを端末内に保存。コメントの保存はダウンロード設定で切り替え可能
- ダウンロードの進捗通知、中止、再試行
- バックグラウンド再生時に Android へジャケット画像を提供

## プロジェクト構成

```text
.
├── app/          Android アプリ（Kotlin / Jetpack Compose）
├── assets/       README 用アセット
├── screen-shot/  アプリのスクリーンショット
└── gradle/       Gradle Wrapper とビルド設定
```

## ビルド

必要なもの：

- Android Studio
- JDK 17 以上
- Android SDK Platform 37

```powershell
.\gradlew.bat :app:assembleDebug
```

APK は `app/build/outputs/apk/debug/app-debug.apk` に生成されます。対応端末は Android 8.0（API 26）以降です。

## アップデート

起動時と「設定 → アプリ情報 → アップデートを確認」から [GitHub Releases](https://github.com/inaho-tech/Nicorier/releases) を確認できます。公開リリースに署名済み APK がある場合は、ダウンロード後に Android のインストール画面を開きます。Android の許可画面が表示された場合は、利用者自身がこの提供元を許可します。

配布用 APK は `jp.nico.client` と既存の配布版と同じ署名鍵を使い、`versionCode` を増やして作成してください。GitHub Release のタグは `v0.9.24` のように指定します。

## 注意事項

ニコニコ動画の利用規約と著作権を確認し、保存する権利のある動画に使用してください。サービスの仕様変更や動画の公開設定により、一部の動画を再生・保存できない場合があります。

## ライセンス

Nicorier は GNU General Public License v3.0 で提供されます。詳しくは [LICENSE](LICENSE) を参照してください。

- 視聴データやコメント取得の一部に [PipePipeExtractor](https://github.com/InfinityLoop1308/PipePipeExtractor/tree/e9818f8ef16d3720107c51f6ee157aecb1da2b70) を使用
- 過去コメント取得に [comment-zouryou](https://github.com/tanbatu/comment-zouryou) を移植。[MIT License](app/src/main/assets/licenses/comment-zouryou.txt)
- アイコンに [Material Symbols Rounded](https://github.com/google/material-design-icons/tree/10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7/symbols/android) を使用。[Apache License 2.0](app/src/main/assets/licenses/material-symbols.txt)
- UI の設計に [Material Design 3 UI/UX スキル](https://github.com/skydashnet/material-design-3-ui-skill) を使用

同梱ライブラリの表記は「マイページ → ライセンス」から確認できます。

## 作者

[Inaho Tech](https://github.com/inaho-tech)
