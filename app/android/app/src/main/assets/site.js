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

  /* out の1つは { t: 行の字, at: [{ n: 要素, from: 行の中で始まる位置, len }] }(at は画面の位置を測るため) */
  function lines(el, out) {
    var buf = "", at = [];
    function end() { if (buf) out.push({ t: buf, at: at }); buf = ""; at = []; }
    function add(text, n) { if (!text) return; at.push({ n: n, from: buf.length, len: text.length }); buf += text; }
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
    var raw = [], say = [], heads = [];
    body.forEach(function (e) { lines(e, raw); });
    /* heads は段落(改行まで)の最初の文の番号 */
    raw.forEach(function (l) { var from = say.length; sentences(l.t, say); if (say.length > from) heads.push(from); });
    if (!say.length) return none;
    var title = textOf(doc, s.title);
    var work = textOf(doc, s.work) || String(doc.title || "").split(" - ")[s.host.test("kakuyomu.jp") ? 1 : 0] || "";
    if (title) {
      say.unshift(title);
      heads = [0].concat(heads.map(function (h) { return h + 1; }));
    }
    return { ok: true, url: none.url, work: work.trim() || title, title: title, say: say, heads: heads };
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

  /* 文字の節の中で、改行を抜いた k 文字目が、元の何文字目か */
  function raw(node, k) {
    var v = node.nodeValue, i = 0;
    for (; i < v.length; i++) if (v[i] !== "\r" && v[i] !== "\n" && k-- === 0) break;
    return i;
  }

  /* 行の中の from 文字目から to 文字目の手前までを囲む範囲(ルビはひとかたまり) */
  function span(doc, line, from, to) {
    var r = doc.createRange(), a, b;
    line.at.forEach(function (p) {
      if (p.from <= from && from < p.from + p.len) a = p;
      if (p.from < to && to <= p.from + p.len) b = p;
    });
    if (!a || !b) return null;
    if (a.n.nodeType === 3) r.setStart(a.n, raw(a.n, from - a.from)); else r.setStartBefore(a.n);
    if (b.n.nodeType === 3) r.setEnd(b.n, raw(b.n, to - b.from - 1) + 1); else r.setEndAfter(b.n);
    return r;
  }

  /* 本文を read() と同じ順にたどり、文ごとに fn(番号, 範囲を作る関数, 行の始まりと終わり) を呼ぶ。fn が何か返したら、そこで終わる */
  function walkSentences(doc, s, fn) {
    var body = first(doc, s.body), index = 0, found;
    if (!body.length) return null;
    var head = first(doc, s.title)[0];
    if (textOf(doc, s.title)) {
      found = fn(index++, function () { var r = doc.createRange(); r.selectNodeContents(head); return r; });
      if (found !== undefined) return found;
    }
    var all = [];
    body.forEach(function (e) { lines(e, all); });
    for (var i = 0; i < all.length; i++) {
      var line = all[i], part = [], cursor = 0;
      sentences(line.t, part);
      for (var k = 0; k < part.length; k++) {
        var from = line.t.indexOf(part[k], cursor), to = from + part[k].length;
        cursor = to;
        found = fn(index++, span.bind(null, doc, line, from, to));
        if (found !== undefined) return found;
      }
    }
    return null;
  }

  /* read() の index 番目の文の、ページの上の範囲 */
  function locate(doc, href, index) {
    var s = site(href);
    if (!s || index < 0) return null;
    return walkSentences(doc, s, function (i, range) { if (i === index) return range(); });
  }

  /* 縦に動かす必要があるのが、ページ全体か、中の欄か */
  function scroller(win, doc, range) {
    var e = range.startContainer;
    if (e.nodeType !== 1) e = e.parentNode;
    for (; e && e !== doc.body && e !== doc.documentElement; e = e.parentNode) {
      var o = win.getComputedStyle(e).overflowY;
      if ((o === "auto" || o === "scroll") && e.scrollHeight > e.clientHeight + 1) return e;
    }
    return null;
  }

  /* 読んでいる文が画面の真ん中に来るように動かす(位置を変えるだけで、ページは書き換えない) */
  function show(win, doc, href, index) {
    var r = locate(doc, href, index);
    if (!r) return false;
    var box = r.getBoundingClientRect();
    if (!box.height) return false;
    var calm = win.matchMedia && win.matchMedia("(prefers-reduced-motion:reduce)").matches;
    var inner = scroller(win, doc, r), middle = win.innerHeight / 2;
    if (inner) { var f = inner.getBoundingClientRect(); middle = (f.top + f.bottom) / 2; }
    (inner || win).scrollBy({ top: (box.top + box.bottom) / 2 - middle, behavior: calm ? "auto" : "smooth" });
    return true;
  }

  /* 画面の(fx, fy)(左上が0、右下が1)にある文の番号。本文の字の上でなければ -1。
     リンクやボタンは、サイトの操作なので数えない */
  function at(win, doc, href, fx, fy) {
    var s = site(href);
    if (!s) return -1;
    var x = fx * win.innerWidth, y = fy * win.innerHeight, el = doc.elementFromPoint(x, y);
    if (!el || el.closest("a,button,input,select,textarea,label,summary,[role=button]")) return -1;
    var places = first(doc, s.body).concat(first(doc, s.title).slice(0, 1));
    if (!places.some(function (e) { return e.contains(el) || el.contains(e); })) return -1;
    var slack = 8;
    var found = walkSentences(doc, s, function (i, range) {
      var r = range();
      if (r && Array.prototype.some.call(r.getClientRects(), function (b) {
        return x >= b.left - 2 && x <= b.right + 2 && y >= b.top - slack && y <= b.bottom + slack;
      })) return i;
    });
    return found === null ? -1 : found;
  }

  var api = { read: read, next: next, prev: prev, show: show, at: at };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.NvSite = api;
})(typeof window !== "undefined" ? window : this);
