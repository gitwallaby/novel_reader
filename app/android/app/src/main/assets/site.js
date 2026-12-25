/* 小説サイトの、いま開いている話のページから、読み上げる文と『次へ』『前へ』を見つける。
   ページは書き換えない(読むだけ。『次へ』『前へ』はサイト自身のリンクを1回押すだけ。読んでいる所へは表示の位置を動かすだけ)。取り出した文は端末の中だけで使う。
   アプリの中のブラウザ(SiteView.java)がこのファイルを読み込んで使う。 */
(function (root) {
  "use strict";
  var SPEAK = /[\p{L}\p{N}]/u, STOP = /[。！？!?]/, CLOSE = /[」』）\)】〉》〕］\]"'”’]/;
  var BLOCK = /^(p|div|li|tr|table|ul|ol|section|article|blockquote|h[1-6])$/;
  var SITES = [
    {
      host: /(^|\.)syosetu\.com$/,
      /* 本文。前書き・後書き(作者の言葉)は読まない */
      body: [".p-novel__body .p-novel__text:not(.p-novel__text--preface):not(.p-novel__text--afterword)", "#novel_honbun", ".p-novel__body"],
      title: [".p-novel__title", ".novel_subtitle"],
      work: [".c-announce-box a[href^='/n']"],
      next: ["a.c-pager__item--next"],
      prev: ["a.c-pager__item--before"]
    },
    {
      host: /(^|\.)kakuyomu\.jp$/,
      body: [".widget-episodeBody"],
      title: [".widget-episodeTitle"],
      work: ["#contentMain-header-workTitle", ".widget-workTitle"],
      next: ["#contentMain-readNextEpisode", ".widget-episode-navigation-next a"],
      prev: ["#contentMain-readPreviousEpisode", ".widget-episode-navigation-prev a"]
    }
  ];
  var NEXT_TEXT = /^(次へ|次の話|次のエピソード|次の話へ)\s*[>＞»→]*$/;
  var PREV_TEXT = /^[<＜«←]*\s*(前へ|前の話|前のエピソード|前の話へ)$/;

  function site(href) {
    var u;
    try { u = new URL(href); } catch (e) { return null; }
    if (u.protocol !== "https:") return null;
    for (var i = 0; i < SITES.length; i++) if (SITES[i].host.test(u.hostname)) return SITES[i];
    return null;
  }
  function first(doc, list) {
    for (var i = 0; i < list.length; i++) {
      var found = doc.querySelectorAll(list[i]);
      if (found.length) return Array.prototype.slice.call(found);
    }
    return [];
  }
  function textOf(doc, list) {
    var e = first(doc, list)[0];
    return e ? e.textContent.replace(/\s+/g, " ").trim() : "";
  }

  /* ルビは読みを使う。傍点のように読みが記号だけのときは、元の字を読む */
  function ruby(el) {
    var base = "", read = "";
    (function walk(n) {
      for (var k = n.firstChild; k; k = k.nextSibling) {
        if (k.nodeType === 3) base += k.nodeValue;
        else if (k.nodeType === 1) {
          var t = k.tagName.toLowerCase();
          if (t === "rt") read += k.textContent;
          else if (t !== "rp") walk(k);
        }
      }
    })(el);
    read = read.trim();
    return SPEAK.test(read) ? read : base.trim();
  }

  /* out の1つは { t: 行の字, a: 行の始まりの要素, b: 終わりの要素 }(a・b は画面の位置を測るため) */
  function lines(el, out) {
    var buf = "", head = null, tail = null;
    function end() { if (buf) out.push({ t: buf, a: head, b: tail }); buf = ""; head = tail = null; }
    function add(text, n) { if (!text) return; buf += text; if (!head) head = n; tail = n; }
    (function walk(node) {
      for (var n = node.firstChild; n; n = n.nextSibling) {
        if (n.nodeType === 3) { add(n.nodeValue.replace(/[\r\n]+/g, ""), n); continue; }
        if (n.nodeType !== 1) continue;
        var t = n.tagName.toLowerCase();
        if (t === "ruby") add(ruby(n), n);
        else if (t === "br") end();
        else if (t === "script" || t === "style" || t === "rt" || t === "rp" || t === "noscript" || t === "iframe") continue;
        else if (BLOCK.test(t)) { end(); walk(n); end(); }
        else walk(n);
      }
    })(el);
    end();
  }

  /* 1行を文に切る(。！？のあと。閉じかっこは前の文に付ける。長すぎる文は読点でも切る) */
  function sentences(line, out) {
    var cur = "", ended = false;
    function push() {
      var s = cur.replace(/^[\s　]+|[\s　]+$/g, "");
      if (SPEAK.test(s)) out.push(s);
      cur = "";
    }
    var chars = Array.from(line);
    for (var i = 0; i < chars.length; i++) {
      var ch = chars[i];
      if (ended && !STOP.test(ch) && !CLOSE.test(ch)) {
        if (!(CLOSE.test(cur.slice(-1)) && (ch === "と" || ch === "っ"))) push();
        ended = false;
      }
      cur += ch;
      if (STOP.test(ch) || (ch === "、" && cur.length > 100)) ended = true;
    }
    push();
  }

  function read(doc, href) {
    var s = site(href), none = { ok: false, url: String(href).split("#")[0], work: "", title: "", say: [] };
    if (!s) return none;
    var body = first(doc, s.body);
    if (!body.length) return none;
    var raw = [], say = [];
    body.forEach(function (e) { lines(e, raw); });
    raw.forEach(function (l) { sentences(l.t, say); });
    if (!say.length) return none;
    var title = textOf(doc, s.title);
    var work = textOf(doc, s.work) || String(doc.title || "").split(" - ")[s.host.test("kakuyomu.jp") ? 1 : 0] || "";
    if (title) say.unshift(title);
    return { ok: true, url: none.url, work: work.trim() || title, title: title, say: say };
  }

  function link(doc, href, key, words) {
    var s = site(href);
    if (!s) return null;
    var found = first(doc, s[key])[0];
    if (!found) {
      found = Array.prototype.filter.call(doc.querySelectorAll("a[href]"), function (a) { return words.test(a.textContent.trim()); })[0];
    }
    if (!found || !found.getAttribute("href")) return null;
    var to;
    try { to = new URL(found.getAttribute("href"), href); } catch (e) { return null; }
    if (to.protocol !== "https:" || !site(to.href) || to.href.split("#")[0] === String(href).split("#")[0]) return null;
    return found;
  }

  /* サイト自身の『次へ』『前へ』を1回押す。無ければ何もしない */
  function press(a) {
    if (!a) return false;
    a.click();
    return true;
  }
  function next(doc, href) { return press(link(doc, href, "next", NEXT_TEXT)); }
  function prev(doc, href) { return press(link(doc, href, "prev", PREV_TEXT)); }

  /* read() の index 番目の文が、ページのどこにあるか。{ a, b, at: その行の中の位置(0〜1) } */
  function locate(doc, href, index) {
    var s = site(href);
    if (!s || index < 0) return null;
    var body = first(doc, s.body);
    if (!body.length) return null;
    var head = first(doc, s.title)[0];
    if (textOf(doc, s.title)) {
      if (index === 0) return { a: head, b: head, at: .5 };
      index--;
    }
    var raw = [];
    body.forEach(function (e) { lines(e, raw); });
    for (var i = 0; i < raw.length; i++) {
      var part = [];
      sentences(raw[i].t, part);
      if (index < part.length) {
        var all = 0, before = 0;
        part.forEach(function (x, k) { all += x.length; if (k < index) before += x.length; });
        return { a: raw[i].a, b: raw[i].b, at: all ? (before + part[index].length / 2) / all : .5 };
      }
      index -= part.length;
    }
    return null;
  }

  /* 読んでいる文が画面の真ん中に来るように動かす(位置を変えるだけで、ページは書き換えない) */
  function show(win, doc, href, index) {
    var p = locate(doc, href, index);
    if (!p || !p.a) return false;
    var r = doc.createRange();
    r.setStartBefore(p.a);
    r.setEndAfter(p.b);
    var box = r.getBoundingClientRect();
    if (!box.height) return false;
    var calm = win.matchMedia && win.matchMedia("(prefers-reduced-motion:reduce)").matches;
    win.scrollBy({ top: box.top + box.height * p.at - win.innerHeight / 2, behavior: calm ? "auto" : "smooth" });
    return true;
  }

  var api = { read: read, next: next, prev: prev, show: show };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.NvSite = api;
})(typeof window !== "undefined" ? window : this);
