# novel_reader(小説を聴く)

ウェブ小説(青空文庫と、アプリ内ブラウザで開くなろう・カクヨム)を端末の読み上げで聴く Android アプリ。版 202612252246

- 画面は「本棚(本棚・履歴・しおり)」と「聴く」の2つ。画面 = index.html、本文の分け方 = aozora.js、読み上げ・出力先の確認・記録 = app/android/app/src/main/java/com/gitwallaby/novelreader/
- 中身は部品に分けてある。画面(index.html)は `part:名前` の区切りが部品1つ(ボタンはすべて part:Btn、一覧の1枚は part:Card が作る)。色・大きさ・余白は index.html の先頭の変数だけで決める(--bg は res の nr_colors.xml と同じ色)。
- Android 側は Player(進行役)・Speech(文→音声)・Talk(会話と地の文)・WavJoin(つなぐ)・Speaker(鳴らす)・Routes(出力先)・Focus(他の音)・Sleep(眠るまで)・Notebook(記録のまとめ役 = Bookmarks 続きの場所・Shelf 本棚・History 履歴・Marks しおり)・Library(青空文庫の作品の控え)・Words(読み方の辞書)・Chime(次の話の音)・SiteView(サイトの表示)・SiteOpener(続きを開く)・SiteScript(本文の取り出し)・SiteTurner(次の話・前の話)・NvPlugin と Reply(画面との窓口)。
- APK は Actions の「APKを作る」で作る(手動)。鍵が未登録のときは、実行の画面の添付に試作が置かれる。
- 「サイトで読む」= アプリ内ブラウザと app/android/app/src/main/assets/site.js(表示中のページから本文と『次へ』『前へ』を見つけ、読んでいる所が画面の真ん中に来るように送る)。ページは加工しない。本文は保存も送信もしない(本棚に残すのは、題名・アドレス・何文目かだけ)。自動の『次へ』は1話を読み終えてから1回だけ押す。
- 題名・作者名・サイト名は、ホームに出さない。題名は設定の『題名を表示する』(初めはオフ)で出る。
- なろうの公式APIは、題名と話数だけ。初めは「使わない」。
- 作品の本文はこのリポジトリに置かない(端末で取得する)。鍵・パスワードも置かない。
