/* 小説サイトの、いま開いている話のページから、読み上げる文と『次へ』『前へ』を見つける。作品の目次のページからは、話の一覧を読み取る。
   なろう・カクヨムは目印で、自分で追加したサイトは『字がいちばん多くまとまっている所』を本文とみなす。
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
      prev: ["a.c-pager__item--before"],
      contents: narouContents
    },
    {
      host: /(^|\.)kakuyomu\.jp$/,
      body: [".widget-episodeBody"],
      title: [".widget-episodeTitle"],
      work: ["#contentMain-header-workTitle", ".widget-workTitle"],
      next: ["#contentMain-readNextEpisode", ".widget-episode-navigation-next a"],
      prev: ["#contentMain-readPreviousEpisode", ".widget-episode-navigation-prev a"],
      contents: kakuyomuContents
    }
  ];
  var NEXT_TEXT = /^(次へ|次の話|次のエピソード|次の話へ|次のページ|次ページ)\s*[>＞»→]*$/;
  var PREV_TEXT = /^[<＜«←]*\s*(前へ|前の話|前のエピソード|前の話へ|前のページ|前ページ)$/;

  /* ---- 追加したサイト(目印が分からない所) ---- */
  /* 本文とみなすのに要る字の数。これより少ないページ(入口や一覧)は読まない */
  var ENOUGH = 150;
  var INLINE = /^(span|ruby|rb|rt|rp|em|strong|b|i|font|u|s|small|big|sup|sub|mark|br|wbr)$/;
  var NOISE = /^(a|nav|header|footer|aside|form|script|style|noscript|select|button|ul|ol|menu|figure|iframe|svg)$/;

  /* まとまり(段落などの入れ物)ごとに字を数え、段落と短い行の分は、すぐ上の入れ物にも足して、いちばん多い所 */
  function mainBody(doc) {
    var own = new Map(), sum = new Map(), best = null, most = ENOUGH - 1;
    (function walk(node, block) {
      for (var n = node.firstChild; n; n = n.nextSibling) {
        if (n.nodeType === 3) {
          var len = n.nodeValue.replace(/\s+/g, "").length;
          if (len) own.set(block, (own.get(block) || 0) + len);
          continue;
        }
        if (n.nodeType !== 1) continue;
        var t = n.tagName.toLowerCase();
        if (NOISE.test(t) || t === "rt" || t === "rp") continue;
        if (INLINE.test(t)) walk(n, block);
        else if (n.getClientRects().length) walk(n, n);
      }
    })(doc.body, doc.body);
    own.forEach(function (len, e) {
      sum.set(e, (sum.get(e) || 0) + len);
      if ((e.tagName === "P" || len < ENOUGH) && e !== doc.body && e.parentElement) sum.set(e.parentElement, (sum.get(e.parentElement) || 0) + len);
    });
    /* 同じ数なら、内側の方 */
    sum.forEach(function (len, e) { if (len > most || (len === most && best && best.contains(e))) { most = len; best = e; } });
    if (!best) return [];
    /* 本文が同じ名前の欄に分かれていれば、まとめて読む */
    if (!best.className || best === doc.body) return [best];
    return Array.prototype.filter.call(best.parentElement.children, function (e) {
      return e === best || (e.tagName === best.tagName && e.className === best.className && sum.has(e));
    });
  }
  /* 本文の前にある、いちばん近い見出し(サイトの上の帯の中のものは除く) */
  function heading(doc) {
    var body = mainBody(doc)[0];
    if (!body) return [];
    var found = Array.prototype.filter.call(doc.querySelectorAll("h1,h2"), function (h) {
      return !h.closest("header,nav,aside") && !body.contains(h) && h.compareDocumentPosition(body) & 4 && h.textContent.trim();
    });
    return found.slice(-1);
  }
  var OTHER = { body: mainBody, title: heading, work: [], next: ["a[rel~=next]"], prev: ["a[rel~=prev]"], contents: nothing, other: true };

  function site(href) {
    var u;
    try { u = new URL(href); } catch (e) { return null; }
    if (u.protocol !== "https:") return null;
    for (var i = 0; i < SITES.length; i++) if (SITES[i].host.test(u.hostname)) return SITES[i];
    return OTHER;
  }
  /* list は目印の並び。追加したサイトでは、探し方そのもの */
  function first(doc, list) {
    if (typeof list === "function") return list(doc);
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
    var work = textOf(doc, s.work) || String(doc.title || "").split(" - ")[s.host && s.host.test("kakuyomu.jp") ? 1 : 0] || "";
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
    /* 追加したサイトでは、同じホストの中だけ */
    if (s.other ? to.hostname !== new URL(href).hostname : site(to.href).other) return null;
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

  /* その文を画面の真ん中(low なら、下の端を画面の一番下。画面より長い文は、頭を上)に合わせるのに、あとどれだけ動かすか */
  var GAP = 4;
  function away(win, doc, href, index, low) {
    var r = locate(doc, href, index);
    if (!r) return null;
    var box = r.getBoundingClientRect();
    if (!box.height) return null;
    var inner = scroller(win, doc, r), top = 0, bottom = win.innerHeight;
    if (inner) { var f = inner.getBoundingClientRect(); top = f.top; bottom = f.bottom; }
    return { inner: inner, by: !low ? (box.top + box.bottom - top - bottom) / 2 : box.height > bottom - top - GAP ? box.top - top : box.bottom - bottom + GAP };
  }

  /* 読んでいる文が画面の真ん中(low なら一番下)に来るように動かす(位置を変えるだけで、ページは書き換えない) */
  function show(win, doc, href, index, low) {
    var a = away(win, doc, href, index, low);
    if (!a) return false;
    var calm = win.matchMedia && win.matchMedia("(prefers-reduced-motion:reduce)").matches;
    (a.inner || win).scrollBy({ top: a.by, behavior: calm ? "auto" : "smooth" });
    return true;
  }

  /* 画面の上に貼り付いている帯(サイトの見出しなど)の下の端。無ければ 0 */
  function ceiling(win, doc) {
    var y = 0;
    for (var i = 0; i < 4; i++) {
      var e = doc.elementFromPoint(win.innerWidth / 2, y + 1), stuck = null;
      for (; e && e !== doc.body && e !== doc.documentElement; e = e.parentElement) {
        if (/^(fixed|sticky)$/.test(win.getComputedStyle(e).position)) stuck = e;
      }
      var b = stuck ? stuck.getBoundingClientRect().bottom : 0;
      if (b <= y || b > win.innerHeight / 2) break;
      y = b;
    }
    return y;
  }

  /* 手で動かしてずれているときに、読み始める文。画面の上の端に見えている文の、次の文。
     index=いま読んでいる文(このページを読んでいなければ -1)。まだ合っている(動きが SLACK より小さい)なら -1 */
  var SLACK = 44;
  function seen(win, doc, href, index, low) {
    var s = site(href), now = index < 0 ? null : away(win, doc, href, index, low);
    if (!s || (now && Math.abs(now.by) < SLACK)) return -1;
    var top = ceiling(win, doc), last = -1;
    var found = walkSentences(doc, s, function (i, range) {
      var r = range(), box = r && r.getBoundingClientRect();
      if (!box || !box.height) return;
      if (last < 0) { var inner = scroller(win, doc, r); if (inner) top = Math.max(top, inner.getBoundingClientRect().top); }
      last = i;
      /* 話の頭が丸ごと見えているときは、頭から */
      if (box.bottom > top + 1) return [i, !i && box.top >= top];
    });
    if (!found) return last;
    if (found[1]) return 0;
    return locate(doc, href, found[0] + 1) ? found[0] + 1 : found[0];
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

  /* ---- 目次 ----
     返す形: { ok, list:[{ n: 話の番号, u: アドレス, t: 題名 }], page, last(目次のページの数), partial(一部だけかもしれない) } */
  function nothing() { return { ok: false, list: [], page: 1, last: 1, partial: false }; }
  function plain(t) { return String(t || "").replace(/\s+/g, " ").trim(); }

  /* 同じサイトの中の、道が path に合うリンク。同じ行き先が2つあれば後の方(上の『1話目から読む』などより、一覧の方を使う) */
  function links(doc, href, selector, path) {
    var here = new URL(href), found = new Map();
    Array.prototype.forEach.call(doc.querySelectorAll(selector), function (a) {
      var to;
      try { to = new URL(a.getAttribute("href"), href); } catch (e) { return; }
      var m = to.protocol === "https:" && to.hostname === here.hostname && path.exec(to.pathname);
      if (!m) return;
      var u = "https://" + to.hostname + to.pathname;
      found.delete(u);
      found.set(u, { u: u, id: m[1], a: a });
    });
    return Array.from(found.values());
  }

  /* なろう: 目次は1ページに100話ずつ(?p=2 …)。話の番号はアドレスの数字 */
  function narouContents(doc, href) {
    var here = new URL(href), code = (/^\/(n[0-9]+[a-z]+)(\/|$)/.exec(here.pathname) || [])[1];
    if (!code) return nothing();
    var path = new RegExp("^/" + code + "/([0-9]+)/?$");
    var found = links(doc, href, ".p-eplist__subtitle[href], .novel_sublist2 .subtitle a[href]", path);
    if (!found.length) found = links(doc, href, "a[href]", path);
    var list = found.map(function (f) { return { n: +f.id, u: f.u, t: plain(f.a.textContent) }; });
    list.sort(function (a, b) { return a.n - b.n; });
    var page = +here.searchParams.get("p") || 1, last = page;
    Array.prototype.forEach.call(doc.querySelectorAll("a[href]"), function (a) {
      var to;
      try { to = new URL(a.getAttribute("href"), href); } catch (e) { return; }
      if (to.hostname === here.hostname && to.pathname.replace(/\/$/, "") === "/" + code) last = Math.max(last, +to.searchParams.get("p") || 1);
    });
    return { ok: list.length > 0, list: list, page: page, last: last, partial: false };
  }

  /* カクヨム: 画面の一覧は章がたたまれていることがあるので、ページに入っている目次の控え(__NEXT_DATA__)を先に使う */
  function kakuyomuState(doc, work) {
    var holder = doc.getElementById("__NEXT_DATA__"), state;
    try { state = JSON.parse(holder.textContent).props.pageProps.__APOLLO_STATE__; } catch (e) { return []; }
    var top = state && state["Work:" + work];
    if (!top) return [];
    var key = top.tableOfContentsV2 ? "tableOfContentsV2" : Object.keys(top).filter(function (k) { return /^tableOfContents/.test(k); })[0];
    var out = [], seen = {};
    (function walk(v) {
      if (Array.isArray(v)) { v.forEach(walk); return; }
      if (!v || typeof v !== "object") return;
      var ref = v.__ref;
      if (!ref) { Object.keys(v).forEach(function (k) { walk(v[k]); }); return; }
      if (seen[ref] || /^Work:/.test(ref) || !state[ref]) return;
      seen[ref] = true;
      var o = state[ref];
      if (!/^Episode:/.test(ref)) { walk(o); return; }
      if (/^[0-9]+$/.test(o.id)) out.push({ u: "https://kakuyomu.jp/works/" + work + "/episodes/" + o.id, t: plain(o.title) });
    })(key ? top[key] : null);
    return out;
  }

  function kakuyomuContents(doc, href) {
    var work = (/^\/works\/([0-9]+)(\/|$)/.exec(new URL(href).pathname) || [])[1];
    if (!work) return nothing();
    var list = kakuyomuState(doc, work), partial = false;
    if (!list.length) {
      partial = true;
      list = links(doc, href, "a[href]", new RegExp("^/works/" + work + "/episodes/([0-9]+)/?$")).map(function (f) {
        var title = f.a.querySelector("[class*=itle]");
        return { u: f.u, t: plain((title || f.a).textContent) };
      });
    }
    list.forEach(function (x, i) { x.n = i + 1; });
    return { ok: list.length > 0, list: list, page: 1, last: 1, partial: partial };
  }

  function contents(doc, href) {
    var s = site(href);
    return s ? s.contents(doc, href) : nothing();
  }

  var api = { read: read, next: next, prev: prev, show: show, seen: seen, at: at, contents: contents };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.NvSite = api;
})(typeof window !== "undefined" ? window : this);
