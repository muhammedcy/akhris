(function () {
  var cfg = null, wrap = null, styleEl = null;
  var pages = 1, cur = 0, W = 0, H = 0;
  var startSt = null, settleUntil = 0, timer = null, started = false;

  function ensure() {
    if (wrap) return;
    var b = document.body;
    wrap = document.createElement('div');
    wrap.id = 'akc';
    while (b.firstChild) wrap.appendChild(b.firstChild);
    b.appendChild(wrap);
    styleEl = document.createElement('style');
    (document.head || document.documentElement).appendChild(styleEl);
  }

  function geom() {
    W = window.innerWidth;
    H = window.innerHeight;
    var m = cfg.margin, two = cfg.two && W > H;
    var cw = two ? (W - 4 * m) / 2 : (W - 2 * m);
    if (cw < 60) cw = 60;
    return { m: m, gap: 2 * m, two: two, cw: cw, h: H - cfg.top - cfg.bottom };
  }

  function build() {
    var g = geom();
    var fam = cfg.font ? 'font-family:' + cfg.font + ' !important;' : '';
    var al = '';
    if (cfg.align == 1) al = '#akc p,#akc div,#akc li,#akc blockquote{text-align:left!important;}';
    if (cfg.align == 2 || cfg.align == 4) al = '#akc p,#akc div,#akc li,#akc blockquote{text-align:justify!important;}';
    var hy = (cfg.align == 3 || cfg.align == 4) ? '#akc{-webkit-hyphens:auto;hyphens:auto;}' : '';
    var css =
      'html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:' + cfg.bg + '!important;color:' + cfg.fg + '!important;-webkit-text-size-adjust:100%;}' +
      '#akc{position:absolute!important;left:' + g.m + 'px;top:' + cfg.top + 'px;width:' + g.cw + 'px!important;height:' + g.h + 'px!important;margin:0!important;padding:0!important;' +
      '-webkit-column-width:' + g.cw + 'px;column-width:' + g.cw + 'px;-webkit-column-gap:' + g.gap + 'px;column-gap:' + g.gap + 'px;-webkit-column-fill:auto;column-fill:auto;' +
      'font-size:' + cfg.size + 'px!important;line-height:' + cfg.lh + '!important;font-weight:' + cfg.weight + ';color:' + cfg.fg + '!important;background:transparent!important;word-wrap:break-word;}' +
      '#akc *{color:inherit!important;background-color:transparent!important;line-height:' + cfg.lh + '!important;max-width:100%!important;box-sizing:border-box;' + fam + '}' +
      '#akc p,#akc div,#akc span,#akc li,#akc td,#akc th,#akc blockquote,#akc a,#akc em,#akc strong,#akc i,#akc b,#akc dd,#akc dt,#akc pre,#akc section{font-size:inherit!important;}' +
      '#akc h1{font-size:1.7em!important;}#akc h2{font-size:1.45em!important;}#akc h3{font-size:1.25em!important;}#akc h4{font-size:1.1em!important;}#akc h5,#akc h6{font-size:1em!important;}' +
      '#akc h1,#akc h2,#akc h3,#akc h4,#akc b,#akc strong{font-weight:700!important;}' +
      '#akc h1,#akc h2,#akc h3{-webkit-column-break-after:avoid;break-after:avoid;}' +
      '#akc sup,#akc sub{font-size:0.7em!important;}' +
      '#akc a{color:' + cfg.link + '!important;}' +
      '#akc img,#akc svg,#akc video{max-width:100%!important;max-height:' + Math.max(50, g.h - 8) + 'px!important;object-fit:contain;-webkit-column-break-inside:avoid;break-inside:avoid;}' +
      '#akc img{height:auto;}' +
      '#akc table{max-width:100%!important;}' +
      al + hy;
    styleEl.textContent = css;
  }

  function measure() {
    var g = geom();
    var sw = wrap.scrollWidth;
    var cols = Math.ceil((sw + g.gap) / (g.cw + g.gap) - 0.02);
    if (cols < 1) cols = 1;
    pages = g.two ? Math.ceil(cols / 2) : cols;
    if (pages < 1) pages = 1;
  }

  function show(p, noAnim) {
    if (p < 0) p = 0;
    if (p > pages - 1) p = pages - 1;
    cur = p;
    wrap.style.transition = (cfg.anim && !noAnim) ? 'transform 0.2s ease' : 'none';
    wrap.style.transform = 'translate3d(' + (-cur * W) + 'px,0,0)';
    if (window.Android) Android.onPage(cur, pages);
  }

  function pageOfRect(r) {
    var x = r.left + cur * W;
    var p = Math.floor(x / W);
    if (p < 0) p = 0;
    if (p > pages - 1) p = pages - 1;
    return p;
  }

  function pageOfId(id) {
    var el = document.getElementById(id);
    if (!el) {
      var n = document.getElementsByName(id);
      if (n && n.length) el = n[0];
    }
    if (!el) return 0;
    var rs = el.getClientRects();
    var r = rs.length ? rs[0] : el.getBoundingClientRect();
    return pageOfRect(r);
  }

  function findRange(term, n) {
    term = (term || '').toLowerCase();
    if (!term) return null;
    var w = document.createTreeWalker(wrap, NodeFilter.SHOW_TEXT, null);
    var node, count = 0, lastRange = null;
    while ((node = w.nextNode())) {
      var s = node.nodeValue.toLowerCase();
      var i = s.indexOf(term);
      while (i >= 0) {
        var r = document.createRange();
        r.setStart(node, i);
        r.setEnd(node, i + term.length);
        lastRange = r;
        if (count == n) return r;
        count++;
        i = s.indexOf(term, i + term.length);
      }
    }
    return lastRange;
  }

  function startPage(st) {
    if (!st) return 0;
    if (st.last) return pages - 1;
    if (st.id) return pageOfId(st.id);
    if (st.find) {
      var r = findRange(st.find, st.n || 0);
      if (r) {
        var rs = r.getClientRects();
        if (rs.length) {
          try {
            var sel = window.getSelection();
            sel.removeAllRanges();
            sel.addRange(r);
          } catch (e) {}
          return pageOfRect(rs[0]);
        }
      }
      return 0;
    }
    if (st.frac != null) return Math.max(0, Math.min(pages - 1, Math.floor(st.frac * pages + 1e-6)));
    return Math.max(0, st.p || 0);
  }

  function relayout() {
    if (!cfg || !wrap) return;
    var f = pages > 0 ? cur / pages : 0;
    build();
    measure();
    var p;
    if (started && Date.now() < settleUntil && startSt && (startSt.id || startSt.find)) p = startPage(startSt);
    else p = Math.min(pages - 1, Math.floor(f * pages + 1e-6));
    show(p, true);
    if (window.Android) Android.onLayout(pages, cur);
  }

  function later() {
    if (timer) clearTimeout(timer);
    timer = setTimeout(relayout, 80);
  }

  window.addEventListener('resize', later);
  window.addEventListener('scroll', function () { window.scrollTo(0, 0); document.documentElement.scrollLeft = 0; document.body.scrollLeft = 0; });

  window.AK = {
    init: function (c, s) {
      cfg = JSON.parse(c);
      startSt = s ? JSON.parse(s) : null;
      ensure();
      if (cfg.lang && !document.documentElement.getAttribute('lang')) document.documentElement.setAttribute('lang', cfg.lang);
      build();
      measure();
      cur = 0;
      var p = startPage(startSt);
      started = true;
      settleUntil = Date.now() + 2500;
      show(p, true);
      if (window.Android) Android.onLayout(pages, cur);
      var imgs = document.images;
      for (var i = 0; i < imgs.length; i++) {
        if (!imgs[i].complete) imgs[i].addEventListener('load', later);
      }
      window.addEventListener('load', later);
      setTimeout(later, 500);
    },
    apply: function (c) {
      cfg = JSON.parse(c);
      if (!wrap) return;
      settleUntil = 0;
      relayout();
    },
    go: function (p) { if (wrap) show(p, false); },
    goFrac: function (f) { if (wrap) show(Math.floor(f * pages + 1e-6), true); },
    gotoId: function (id) { if (wrap) show(pageOfId(id), true); },
    selection: function () { var s = window.getSelection(); return s ? s.toString() : ''; },
    clearSel: function () { var s = window.getSelection(); if (s) s.removeAllRanges(); },
    pageText: function () {
      if (!wrap) return '';
      var w = document.createTreeWalker(wrap, NodeFilter.SHOW_TEXT, null);
      var out = [], node, r = document.createRange();
      while ((node = w.nextNode())) {
        var t = node.nodeValue;
        if (!t || !t.trim()) continue;
        r.selectNodeContents(node);
        var rs = r.getClientRects();
        if (!rs.length) continue;
        if (rs[0].left >= -2 && rs[0].left < W) out.push(t.trim());
      }
      return out.join(' ');
    }
  };
})();
