(function () {
  var cfg = null, st = null, wrap = null;
  var pages = 1, cur = 0, W = 0, target = 0, moved = false, timer = null;
  var idxTxt = null, idxNodes = null, idxOffs = null, lastSnip = null;
  var M = 22, TOP = 26, BOTTOM = 40;

  function ensure() {
    if (wrap) return;
    var b = document.body;
    wrap = document.createElement('div');
    wrap.id = 'akc';
    while (b.firstChild) wrap.appendChild(b.firstChild);
    b.appendChild(wrap);
    st = document.createElement('style');
    (document.head || document.documentElement).appendChild(st);
  }

  function css() {
    W = window.innerWidth;
    var H = window.innerHeight - TOP - BOTTOM, cw = W - 2 * M, g = 2 * M;
    st.textContent =
      'html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;' +
      'background:' + cfg.bg + '!important;color:' + cfg.fg + '!important;-webkit-text-size-adjust:100%!important;}' +
      '#akc{position:absolute!important;left:' + M + 'px;top:' + TOP + 'px;width:' + cw + 'px!important;height:' + H + 'px!important;' +
      'margin:0!important;padding:0!important;-webkit-column-width:' + cw + 'px;column-width:' + cw + 'px;' +
      '-webkit-column-gap:' + g + 'px;column-gap:' + g + 'px;column-fill:auto;' +
      'font-size:' + cfg.size + 'px!important;line-height:1.6!important;overflow-wrap:break-word;word-wrap:break-word;' +
      'color:' + cfg.fg + '!important;will-change:transform;}' +
      '#akc *{color:inherit!important;background-color:transparent!important;max-width:100%!important;box-sizing:border-box!important;' +
      'line-height:1.6!important;position:static!important;float:none!important;}' +
      '#akc div,#akc section,#akc p,#akc body,#akc article{height:auto!important;min-height:0!important;}' +
      '#akc p,#akc div,#akc span,#akc li,#akc td,#akc th,#akc a,#akc em,#akc i,#akc b,#akc strong,#akc blockquote,#akc section,#akc font,#akc small,#akc big{font-size:inherit!important;}' +
      '#akc p{text-align:justify;-webkit-hyphens:auto;hyphens:auto;}' +
      '#akc h1{font-size:1.6em!important;}#akc h2{font-size:1.4em!important;}#akc h3{font-size:1.2em!important;}#akc h4,#akc h5,#akc h6{font-size:1.05em!important;}' +
      '#akc h1,#akc h2,#akc h3{-webkit-column-break-after:avoid;break-after:avoid;}' +
      '#akc img,#akc svg,#akc image{max-width:100%!important;max-height:' + (H - 10) + 'px!important;height:auto!important;object-fit:contain;' +
      '-webkit-column-break-inside:avoid;break-inside:avoid;}' +
      '#akc pre{white-space:pre-wrap!important;}' +
      '#akc table{width:100%!important;table-layout:fixed!important;}' +
      '#akc a{text-decoration:underline;}';
  }

  function measure() {
    var n = Math.ceil(wrap.scrollWidth / W - 0.02);
    pages = n < 1 ? 1 : n;
  }

  function report() {
    if (!window.Android) return;
    Android.onPage(cur, pages);
    Android.onScroll(moved ? cur / pages : target);
  }

  function show(p, anim) {
    if (p < 0) p = 0;
    if (p > pages - 1) p = pages - 1;
    cur = p;
    wrap.style.transition = anim ? 'transform 0.28s ease-out' : 'none';
    wrap.style.transform = 'translate3d(' + (-cur * W) + 'px,0,0)';
    report();
  }

  function pageForFrac(f) {
    if (f >= 0.999) return pages - 1;
    return Math.max(0, Math.min(pages - 1, Math.floor(f * pages + 1e-6)));
  }

  function pageOfRect(r) {
    var p = Math.floor((r.left - M + cur * W + 2) / W);
    return Math.max(0, Math.min(pages - 1, p));
  }

  function layout(keep) {
    var f = keep;
    css();
    measure();
    idxTxt = null;
    show(pageForFrac(f), false);
  }

  function later() {
    if (timer) clearTimeout(timer);
    timer = setTimeout(function () { layout(moved ? cur / pages : target); }, 120);
  }

  function buildIdx() {
    var w = document.createTreeWalker(wrap, NodeFilter.SHOW_TEXT, null), n, sp = true;
    var t = [], nodes = [], offs = [];
    while ((n = w.nextNode())) {
      var v = n.nodeValue;
      for (var i = 0; i < v.length; i++) {
        var c = v.charAt(i);
        if (/\s/.test(c)) { if (sp) continue; c = ' '; sp = true; } else sp = false;
        t.push(c.toLowerCase()); nodes.push(n); offs.push(i);
      }
      if (!sp) { t.push(' '); nodes.push(n); offs.push(v.length); sp = true; }
    }
    idxTxt = t.join(''); idxNodes = nodes; idxOffs = offs;
  }

  function pageOfText(snip, f) {
    if (!idxTxt) buildIdx();
    var key = (snip || '').replace(/\s+/g, ' ').trim().toLowerCase();
    if (key.length > 40) key = key.substring(0, 40);
    if (!key) return -1;
    var want = f * idxTxt.length, best = -1;
    for (var i = idxTxt.indexOf(key); i >= 0; i = idxTxt.indexOf(key, i + 1)) {
      if (best < 0 || Math.abs(i - want) < Math.abs(best - want)) best = i;
    }
    if (best < 0) return -1;
    try {
      var r = document.createRange();
      var node = idxNodes[best], off = Math.min(idxOffs[best], node.nodeValue.length);
      r.setStart(node, off);
      r.setEnd(node, Math.min(off + 1, node.nodeValue.length));
      var rs = r.getClientRects();
      if (!rs.length) return -1;
      return pageOfRect(rs[0]);
    } catch (e) { return -1; }
  }

  window.addEventListener('resize', later);
  window.addEventListener('scroll', function () { if (window.scrollX || window.scrollY) window.scrollTo(0, 0); });

  window.AK = {
    init: function (c, f) {
      cfg = JSON.parse(c);
      ensure();
      target = f;
      layout(f);
      setTimeout(later, 300);
      window.addEventListener('load', later);
      var imgs = document.images;
      for (var i = 0; i < imgs.length; i++) if (!imgs[i].complete) imgs[i].addEventListener('load', later);
      if (window.Android) Android.onReady();
    },
    apply: function (c) {
      var f = moved ? cur / pages : target;
      cfg = JSON.parse(c);
      target = f;
      layout(f);
    },
    page: function (d) {
      moved = true;
      if (d > 0) { if (cur >= pages - 1) return 'end'; show(cur + 1, true); }
      else { if (cur <= 0) return 'start'; show(cur - 1, true); }
      return 'ok';
    },
    followText: function (snip, f) {
      if (!wrap || snip === lastSnip) return;
      lastSnip = snip;
      moved = true;
      var p = pageOfText(snip, f);
      if (p < 0) p = pageForFrac(f);
      if (p != cur) show(p, true);
    },
    pageStart: function () {
      if (!wrap) return '';
      var w = document.createTreeWalker(wrap, NodeFilter.SHOW_TEXT, null), n, r = document.createRange();
      while ((n = w.nextNode())) {
        var v = n.nodeValue;
        if (!v || !v.trim()) continue;
        for (var i = 0; i < v.length; i += 8) {
          r.setStart(n, i); r.setEnd(n, Math.min(i + 1, v.length));
          var rs = r.getClientRects();
          if (rs.length && rs[0].left >= M - 4 && rs[0].left < W) {
            var s = v.substring(i);
            var k = s.search(/\s/);
            if (k > 0 && i > 0) s = s.substring(k + 1);
            return s.substring(0, 80);
          }
        }
      }
      return '';
    }
  };
})();
