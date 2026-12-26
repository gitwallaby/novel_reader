/* 青空文庫の作品ページ(XHTML)を、話と文に分ける。文は {s: 画面に出す字, r: 読み上げる字(ルビがあれば読み)} */
(function (root) {
  "use strict";
  var SPEAK = /[\p{L}\p{N}]/u, STOP = /[。！？!?]/, CLOSE = /[」』）\)】〉》〕］\]"'”’]/;

  function parse(html, DOMParserImpl) {
    var doc = new (DOMParserImpl || root.DOMParser)().parseFromString(html, "text/html");
    var main = doc.querySelector(".main_text");
    if (!main) throw new Error("本文が見つかりません");
    var text = function (sel) {
      return Array.prototype.map.call(doc.querySelectorAll(sel), function (e) { return e.textContent.trim(); }).filter(Boolean).join(" ");
    };
    var chapters = [], cur = null, heads = [], buf = [], fresh = true;

    function chapter() {
      if (!cur) { cur = { title: "", sentences: [], body: false }; chapters.push(cur); }
      return cur;
    }
    function push(s, r) {
      s = s.replace(/^[\s　]+|[\s　]+$/g, "");
      r = r.replace(/^[\s　]+|[\s　]+$/g, "");
      if (!s) return;
      var c = chapter();
      if (!SPEAK.test(r)) {
        var last = c.sentences[c.sentences.length - 1];
        if (last) last.s += s;
        return;
      }
      c.sentences.push(fresh ? { s: s, r: r, h: true } : { s: s, r: r });
      fresh = false;
      c.body = true;
    }
    /* buf(1文字ずつ。ルビはひとかたまり)を文に切る */
    function flush() {
      var s = "", r = "", ended = false;
      fresh = true;
      for (var i = 0; i < buf.length; i++) {
        var p = buf[i];
        if (ended && !STOP.test(p.s) && !CLOSE.test(p.s)) {
          /* 「…。」と言った のように、閉じかっこの後に『と』が続くときは切らない */
          if (!(CLOSE.test(s.slice(-1)) && (p.s === "と" || p.s === "っ"))) { push(s, r); s = ""; r = ""; }
          ended = false;
        }
        s += p.s; r += p.r;
        if (STOP.test(p.s)) ended = true;
        else if (p.s === "、" && s.length > 100) ended = true;
      }
      push(s, r);
      buf = [];
    }
    function add(s, r) {
      for (var i = 0; i < s.length; i++) {
        var ch = String.fromCodePoint(s.codePointAt(i));
        if (ch.length > 1) i++;
        if (ch === "\n" || ch === "\r") continue;
        buf.push({ s: ch, r: r === undefined ? ch : r });
      }
    }
    function rubyParts(el) {
      var base = "", read = "";
      (function walk(n) {
        for (var k = n.firstChild; k; k = k.nextSibling) {
          if (k.nodeType === 3) base += k.nodeValue;
          else if (k.nodeType === 1) {
            var t = k.tagName.toLowerCase();
            if (t === "rt") read += k.textContent;
            else if (t === "img") base += "※";
            else if (t !== "rp" && !k.classList.contains("notes")) walk(k);
          }
        }
      })(el);
      return { s: base.trim(), r: read.trim() };
    }
    function heading(el) {
      var level = /o-midashi/.test(el.className) ? 0 : /naka-midashi/.test(el.className) ? 1 : 2;
      var h = [], keep = buf;
      buf = []; walk(el);
      buf.forEach(function (p) { h.push(p); });
      buf = keep;
      var s = h.map(function (p) { return p.s; }).join("").trim();
      var r = h.map(function (p) { return p.r; }).join("").trim();
      if (!s) return;
      heads.length = level;
      heads[level] = s;
      var title = heads.filter(Boolean).join("　");
      /* 大見出しのすぐ後の中見出しは、同じ話にまとめる */
      if (!cur || cur.body) { cur = { title: title, sentences: [], body: false }; chapters.push(cur); }
      else cur.title = title;
      if (SPEAK.test(r)) cur.sentences.push({ s: s, r: r, h: true });
    }
    function walk(node) {
      for (var n = node.firstChild; n; n = n.nextSibling) {
        if (n.nodeType === 3) { add(n.nodeValue); continue; }
        if (n.nodeType !== 1) continue;
        var t = n.tagName.toLowerCase(), cls = typeof n.className === "string" ? n.className : "";
        if (t === "ruby") {
          var p = rubyParts(n);
          if (p.s) buf.push({ s: p.s, r: p.r || p.s });
        } else if (t === "br") flush();
        else if (t === "img") { if (/gaiji/.test(cls)) buf.push({ s: "※", r: "" }); }
        else if (t === "script" || t === "style" || t === "rp" || t === "rt" || n.classList.contains("notes")) continue;
        else if (/^h[1-6]$/.test(t) && /midashi/.test(cls)) { flush(); heading(n); }
        else if (t === "div" || t === "p" || t === "table" || t === "tr" || t === "li") { flush(); walk(n); flush(); }
        else walk(n);
      }
    }
    walk(main);
    flush();
    chapters = chapters.filter(function (c) { return c.sentences.length; });
    chapters.forEach(function (c) { delete c.body; });
    if (!chapters.length) throw new Error("本文が見つかりません");
    var info = [];
    Array.prototype.forEach.call(doc.querySelectorAll(".bibliographical_information, .after_text"), function (e) {
      var c = e.cloneNode(true);
      Array.prototype.forEach.call(c.querySelectorAll("br"), function (b) { b.parentNode.replaceChild(doc.createTextNode("\n"), b); });
      var x = c.textContent.replace(/\n{2,}/g, "\n").trim();
      if (x) info.push(x);
    });
    return { title: text("h1.title"), author: text("h2.author"), translator: text("h2.translator"), chapters: chapters, info: info.join("\n\n") };
  }

  var api = { parse: parse };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.Aozora = api;
})(typeof window !== "undefined" ? window : this);
