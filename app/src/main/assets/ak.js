(function () {
  var cfg = null, st = null, target = 0, moved = false, timer = null;

  function css() {
    st.textContent =
      'html,body{margin:0!important;padding:0!important;width:auto!important;max-width:100%!important;height:auto!important;' +
      'overflow-x:hidden!important;background:' + cfg.bg + '!important;color:' + cfg.fg + '!important;-webkit-text-size-adjust:100%!important;}' +
      'body{padding:20px 22px 90px 22px!important;font-size:' + cfg.size + 'px!important;line-height:1.6!important;' +
      'word-wrap:break-word!important;overflow-wrap:break-word!important;}' +
      'body *{color:inherit!important;background-color:transparent!important;max-width:100%!important;box-sizing:border-box!important;' +
      'line-height:1.6!important;position:static!important;float:none!important;}' +
      'body p,body div,body span,body li,body td,body th,body a,body em,body i,body b,body strong,body blockquote,body section,body font,body small,body big{font-size:inherit!important;}' +
      'body h1{font-size:1.6em!important;}body h2{font-size:1.4em!important;}body h3{font-size:1.2em!important;}body h4,body h5,body h6{font-size:1.05em!important;}' +
      'body img,body svg,body image{max-width:100%!important;height:auto!important;}' +
      'body pre{white-space:pre-wrap!important;}' +
      'body table{width:100%!important;table-layout:fixed!important;}' +
      'body a{text-decoration:underline;}';
  }

  function max() { return Math.max(0, document.documentElement.scrollHeight - window.innerHeight); }
  function frac() { var m = max(); return m > 0 ? Math.min(1, window.scrollY / m) : 0; }
  function go(f) { window.scrollTo(0, Math.round(f * max())); }
  function report() { if (window.Android) Android.onScroll(moved ? frac() : target); }

  window.addEventListener('scroll', function () {
    if (timer) return;
    timer = setTimeout(function () { timer = null; report(); }, 250);
  });
  window.addEventListener('touchstart', function () { moved = true; }, { passive: true });
  window.addEventListener('resize', function () { if (!moved) go(target); });

  window.AK = {
    init: function (c, f) {
      cfg = JSON.parse(c);
      st = document.createElement('style');
      (document.head || document.documentElement).appendChild(st);
      css();
      target = f;
      go(f);
      setTimeout(function () { if (!moved) go(target); }, 300);
      setTimeout(function () { if (!moved) go(target); }, 1000);
      window.addEventListener('load', function () { if (!moved) go(target); });
      if (window.Android) Android.onReady();
    },
    apply: function (c) {
      var f = moved ? frac() : target;
      cfg = JSON.parse(c);
      css();
      target = f;
      go(f);
      setTimeout(function () { go(f); }, 100);
    },
    follow: function (f) { target = f; go(f); },
    page: function (d) {
      moved = true;
      var h = window.innerHeight, m = max(), y = window.scrollY;
      var step = h - Math.round(cfg.size * 1.6 * 1.5);
      if (d > 0) {
        if (y >= m - 2) return 'end';
        window.scrollTo(0, Math.min(m, y + step));
      } else {
        if (y <= 2) return 'start';
        window.scrollTo(0, Math.max(0, y - step));
      }
      return 'ok';
    }
  };
})();
