# novel_reader(小説を聴く)

ウェブ小説(青空文庫と、アプリ内ブラウザで開くなろう・カクヨム)を端末の読み上げで聴く Android アプリ。版 202612251327

- 画面 = index.html、本文の分け方 = aozora.js、読み上げ・出力先の確認 = app/android/app/src/main/java/com/gitwallaby/novelreader/
- 中身は部品に分けてある。画面(index.html)は `part:名前` の区切りが部品1つ(ボタンはすべて part:Btn が作る)。Android 側は Player(進行役)・Speech(文→音声)・Speaker(鳴らす)・Routes(出力先)・Focus(他の音)・Bookmarks(続きの位置)・SiteView(サイトの表示)・SiteScript(本文の取り出し)・SiteTurner(次の話)。
- APK は Actions の「APKを作る」で作る(手動)。鍵が未登録のときは、実行の画面の添付に試作が置かれる。
- 「サイトで読む」= SiteView.java(アプリ内ブラウザ)と app/android/app/src/main/assets/site.js(表示中のページから本文と『次へ』を見つける)。ページは加工しない。本文は保存も送信もしない。『次へ』は1話を読み終えてから1回だけ押す。
- なろうの公式APIは、題名と話数だけ。初めは「使わない」。
- 作品の本文はこのリポジトリに置かない(端末で取得する)。鍵・パスワードも置かない。
