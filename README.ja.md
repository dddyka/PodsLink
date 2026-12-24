[简体中文](README.md) · [繁體中文](README.zh-Hant.md) · [English](README.en.md) · [日本語](README.ja.md) · [한국어](README.ko.md)

# PodsLink Duo · 0.7.1 Beta

Bluetooth で AirPods Pro 3 の接続先を Android 17 スマートフォン 2 台の間で切り替えます。root 化やインターネット権限は不要です。

**[APK をダウンロード · 0.7.1](https://github.com/dddyka/PodsLink/releases/download/v0.7.1/PodsLink-0.7.1.apk)** · [ソースコード](https://github.com/dddyka/PodsLink/releases/download/v0.7.1/PodsLink-0.7.1-source.zip) · [過去のバージョン](downloads/README.md#history) · [SHA-256](downloads/SHA256SUMS)

## 0.7.1 の更新内容

画面遷移時にタイトルが重なる問題を修正し、空色と夜空を基調にしたテーマを追加しました。右上のボタンでライト、ダーク、システム設定に合わせるモードを選べます。

Xiaomi で確認画面が出ない場合は、まずホーム画面を確認してください。未追加の場合はアプリのウィジェット設定からランチャーの権限を確認して再試行するか、ホーム画面から手動で追加できます。

## 0.5.4 からの変更点

ステータスバーに左右のイヤホンのうち残量が少ない方の値を表示できます。接続診断後に使用状況を再同期し、一時的な使用中の表示が切り替えを妨げる問題を軽減しました。

両方の端末で上書き更新してください。署名が一致しない場合はアンインストールせず、入手元を確認してください。

ロジックの検査は全 255 項目に合格しました。本版の切り替え時間、電池消費、ランチャーの権限は Xiaomi 14 Ultra と Galaxy Z Flip6 の実機では未検証です。

## 2 台の設定

端末同士をペアリングし、両方に同じ AirPods を登録します。それぞれでイヤホンを選んでバックグラウンド監視を有効にし、端末切り替え画面で相手を選んで自動切り替えをオンにします。

[Release notes](https://github.com/dddyka/PodsLink/releases/tag/v0.7.1) · [GPL-3.0-only](LICENSE) · [Third-party notices](THIRD_PARTY.md) · AI-assisted development
