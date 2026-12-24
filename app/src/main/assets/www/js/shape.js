/* 形状探测与裁切
   三级判定：原生桥（最准）> 屏幕比例推测 > 用户手动指定
   判定结果写入 <html data-shape>，并算出 clip-path 与安全框。 */

(function () {
  var root = document.documentElement;
  var KEY = 'qw.shape';
  var state = { shape: 'round', from: 'auto', w: 0, h: 0, round: true, api: 0 };

  function bridge() {
    try {
      if (window.WatchBridge && typeof WatchBridge.getShape === 'function') {
        var raw = WatchBridge.getShape();
        if (raw) return JSON.parse(raw);
      }
    } catch (e) {}
    return null;
  }

  function measure() {
    var w = window.innerWidth || 320;
    var h = window.innerHeight || 320;
    var n = bridge();
    var round;

    if (n && typeof n.round === 'boolean' && n.w > 0) {
      round = n.round;
      state.from = 'native';
      state.api = n.api || 0;
    } else {
      // 没有原生桥（浏览器预览）时按比例猜：近似正方 => 圆表
      var d = Math.abs(w - h) / Math.max(w, h);
      round = d < 0.06;
      state.from = 'ratio';
    }

    state.w = w;
    state.h = h;
    state.round = round;

    var ratio = Math.abs(w - h) / Math.max(w, h);
    var shape = round ? 'round' : (ratio < 0.22 ? 'square' : 'rect');
    state.shape = shape;
    return shape;
  }

  function apply(shape) {
    root.setAttribute('data-shape', shape);

    var m = Math.min(window.innerWidth || 320, window.innerHeight || 320);

    // 分三档：大表用默认字，320/360 用 s，240 一类更小的用 xs
    root.setAttribute('data-size', m < 300 ? 'xs' : (m < 400 ? 's' : 'n'));

    var radius;
    if (shape === 'round') radius = '50%';
    else if (shape === 'square') radius = Math.round(m * 0.24) + 'px';
    else radius = Math.round(m * 0.10) + 'px';

    // 用 border-radius 而不是 clip-path：Wear OS 2 的 WebView 不认识 inset round
    root.style.setProperty('--radius', radius);
    root.style.setProperty('--dots-y', shape === 'round' ? '14%' : '5.5%');
  }

  function forced() {
    try { return localStorage.getItem(KEY) || 'auto'; } catch (e) { return 'auto'; }
  }

  /* 调试用：index.html?shape=round|square|rect 直接指定，方便在电脑上预览 */
  function urlShape() {
    try {
      var m = /[?&]shape=(round|square|rect)/.exec(location.search);
      return m ? m[1] : null;
    } catch (e) { return null; }
  }

  function refresh() {
    var shape = measure();
    var q = urlShape();
    var f = forced();
    if (q) {
      shape = q;
      state.from = '预览参数';
    } else if (f !== 'auto') {
      shape = f;
      state.from = '用户指定';
    } else if (state.from === 'native') {
      state.from = '系统上报';
    } else {
      state.from = '比例推测';
    }
    state.shape = shape;
    apply(shape);
    if (window.__onShape) window.__onShape(state);
  }

  function setForce(v) {
    try {
      if (v === 'auto') localStorage.removeItem(KEY);
      else localStorage.setItem(KEY, v);
    } catch (e) {}
    refresh();
  }

  window.Shape = {
    get: function () { return state; },
    set: setForce,
    refresh: refresh
  };

  var t = 0;
  window.addEventListener('resize', function () {
    clearTimeout(t);
    t = setTimeout(refresh, 120);
  }, { passive: true });
  window.addEventListener('orientationchange', function () {
    setTimeout(refresh, 260);
  }, { passive: true });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', refresh);
  } else {
    refresh();
  }
  // 原生桥可能比 DOM 稍晚就绪，补两次
  setTimeout(refresh, 260);
  setTimeout(refresh, 900);
})();