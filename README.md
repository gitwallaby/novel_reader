# novel_reader(小説を聴く)

ウェブ小説(青空文庫と、アプリ内ブラウザで開くなろう・カクヨム)を端末の読み上げで聴く Android アプリ。版 202612251114

- 画面 = index.html、本文の分け方 = aozora.js、読み上げ・出力先の確認 = app/android/app/src/main/java/com/gitwallaby/novelreader/
- APK は Actions の「APKを作る」で作る(手動)。鍵が未登録のときは、実行の画面の添付に試作が置かれる。
- 「サイトで読む」= SiteView.java(アプリ内ブラウザ)と app/android/app/src/main/assets/site.js(表示中のページから本文と『次へ』を見つける)。ページは加工しない。本文は保存も送信もしない。『次へ』は1話を読み終えてから1回だけ押す。
- なろうの公式APIは、題名と話数だけ。初めは「使わない」。
- 作品の本文はこのリポジトリに置かない(端末で取得する)。鍵・パスワードも置かない。
