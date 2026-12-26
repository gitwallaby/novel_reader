/* 本物の青空文庫の作品を1回だけ取って、話と文の数を出す(本文は出さない) */
const path = require("path");
const { JSDOM } = require("jsdom");
const A = require(path.join(__dirname, "..", "aozora.js"));
const DOMParser = new JSDOM("").window.DOMParser;
const WORKS = [
  "https://www.aozora.gr.jp/cards/000148/files/773_14560.html",
  "https://www.aozora.gr.jp/cards/000148/files/752_14964.html"
];
(async () => {
  let bad = 0;
  for (const url of WORKS) {
    const res = await fetch(url);
    if (!res.ok) { console.log(url, "取得できません", res.status); bad++; continue; }
    const w = A.parse(new TextDecoder("shift_jis").decode(await res.arrayBuffer()), DOMParser);
    const all = w.chapters.flatMap(c => c.sentences);
    console.log(w.title, "/ 話:", w.chapters.length, "/ 文:", all.length, "/ 段落:", all.filter(s => s.h).length, "/ 一番長い文:", Math.max(...all.map(s => s.r.length)), "字 / 記号が残った文:", all.filter(s => /［＃|《|》/.test(s.r)).length);
    console.log("  話の名前(最初の3つ):", w.chapters.slice(0, 3).map(c => c.title).join(" | "), "/ 作品の情報:", w.info.length, "字");
    if (w.chapters.length < 2 || all.length < 100) bad++;
    await new Promise(r => setTimeout(r, 3000));
  }
  process.exit(bad ? 1 : 0);
})();
