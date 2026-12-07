/* 交互与数据：时间、电量、翻页、应用环坐标 */

(function () {
  var pages = Array.prototype.slice.call(document.querySelectorAll('.page'));
  var dots = Array.prototype.slice.call(document.querySelectorAll('.dot'));
  var ring = document.getElementById('ring');
  var clockEl = document.getElementById('clock');
  var dateEl = document.getElementById('date');
  var battEl = document.getElementById('batt');
  var hintEl = document.getElementById('hint');
  var idx = 0;

  var WEEK = ['日', '一', '二', '三', '四', '五', '六'];

  function pad(n) { return n < 10 ? '0' + n : '' + n; }

  function tick() {
    var d = new Date();
    clockEl.textContent = pad(d.getHours()) + ':' + pad(d.getMinutes());
    dateEl.textContent = (d.getMonth() + 1) + '月' + d.getDate() + '日 周' + WEEK[d.getDay()];
  }

  function battery() {
    var v = -1;
    try {
      if (window.WatchBridge && WatchBridge.getBattery) v = WatchBridge.getBattery();
    } catch (e) {}
    battEl.textContent = v >= 0 ? v + '%' : '--%';
  }

  /* 步数与心率：原生侧节流推送，另加 5 秒轮询兜底 */
  var stepsEl = document.getElementById('steps');
  var heartEl = document.getElementById('heart');

  function paintHealth(s, h) {
    if (stepsEl) stepsEl.textContent = (s >= 0 ? s : '--') + ' 步';
    if (heartEl) heartEl.textContent = (h > 0 ? h : '--') + ' bpm';
  }

  window.__sensors = function (s, h) { paintHealth(s, h); };

  function pollSensors() {
    var s = -1, h = 0;
    try {
      if (window.WatchBridge) {
        if (WatchBridge.getSteps) s = WatchBridge.getSteps();
        if (WatchBridge.getHeart) h = WatchBridge.getHeart();
      }
    } catch (e) {}
    paintHealth(s, h);
  }

  function haptic() {
    try { if (window.WatchBridge && WatchBridge.tap) WatchBridge.tap(); } catch (e) {}
  }

  function go(i) {
    if (i < 0 || i >= pages.length || i === idx) return;
    pages[idx].classList.remove('is-active');
    dots[idx].classList.remove('on');
    idx = i;
    pages[idx].classList.add('is-active');
    dots[idx].classList.add('on');
    haptic();
  }

  /* 圆表：6 个应用沿圆周均布；方表由 CSS grid 接管，这里清空坐标 */
  function layoutRing() {
    var safe = document.getElementById('safe');
    var shape = document.documentElement.getAttribute('data-shape');
    var items = ring.querySelectorAll('.app');
    if (shape !== 'round') {
      for (var k = 0; k < items.length; k++) {
        items[k].style.removeProperty('--x');
        items[k].style.removeProperty('--y');
      }
      return;
    }
    var s = Math.min(safe.clientWidth, safe.clientHeight);
    if (!s) return;
    var r = s * 0.345;
    for (var i = 0; i < items.length; i++) {
      var a = (-90 + i * (360 / items.length)) * Math.PI / 180;
      items[i].style.setProperty('--x', (Math.cos(a) * r).toFixed(1) + 'px');
      items[i].style.setProperty('--y', (Math.sin(a) * r).toFixed(1) + 'px');
    }
  }

  /* 设置页信息 */
  function paintState(s) {
    var name = { round: '圆形', square: '方形圆角', rect: '长条矩形' }[s.shape] || s.shape;
    var el = function (id) { return document.getElementById(id); };
    if (el('sShape')) el('sShape').textContent = name;
    if (el('sFrom')) el('sFrom').textContent = s.from;
    if (el('sSize')) el('sSize').textContent = s.w + ' × ' + s.h;
    if (el('shapeLine')) {
      el('shapeLine').textContent = '已识别为' + name + '，内容自动收进安全区，圆角处不会切字。';
    }
    var btns = document.querySelectorAll('[data-force]');
    for (var i = 0; i < btns.length; i++) {
      var f = btns[i].getAttribute('data-force');
      var on = (f === 'auto' && s.from !== '用户指定') || f === s.shape;
      btns[i].classList.toggle('on', !!on);
    }
    layoutRing();
  }

  window.__onShape = function (s) { paintState(s); };

  /* 手势 */
  var sx = 0, sy = 0, tracking = false;
  var stage = document.getElementById('stage');

  stage.addEventListener('touchstart', function (e) {
    if (e.touches.length !== 1) return;
    tracking = true;
    sx = e.touches[0].clientX;
    sy = e.touches[0].clientY;
  }, { passive: true });

  stage.addEventListener('touchend', function (e) {
    if (!tracking) return;
    tracking = false;
    var t = e.changedTouches[0];
    var dx = t.clientX - sx;
    var dy = t.clientY - sy;
    if (Math.abs(dx) > 34 && Math.abs(dx) > Math.abs(dy) * 1.4) {
      go(idx + (dx < 0 ? 1 : -1));
    }
  }, { passive: true });

  /* 桌面预览用方向键 */
  document.addEventListener('keydown', function (e) {
    if (e.key === 'ArrowRight') go(idx + 1);
    if (e.key === 'ArrowLeft') go(idx - 1);
  });

  /* 应用点击 */
  ring.addEventListener('click', function (e) {
    var btn = e.target.closest ? e.target.closest('.app') : null;
    if (!btn) return;
    var app = btn.getAttribute('data-app');
    haptic();
    if (app === 'face') go(0);
    else if (app === 'settings') go(3);
    else if (app === 'heart' || app === 'weather' || app === 'timer' || app === 'music') go(2);
  });

  /* 形状校准按钮 */
  document.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('[data-force]') : null;
    if (!b) return;
    haptic();
    window.Shape.set(b.getAttribute('data-force'));
    setTimeout(layoutRing, 60);
  });

  /* 返回键：先回表盘 */
  window.__watchBack = function () {
    if (idx !== 0) go(0);
  };

  window.addEventListener('resize', function () {
    setTimeout(layoutRing, 160);
  }, { passive: true });

  tick();
  setInterval(tick, 1000);
  battery();
  setInterval(battery, 20000);
  pollSensors();
  setInterval(pollSensors, 5000);

  setTimeout(function () {
    if (hintEl) hintEl.classList.add('gone');
  }, 6000);

  setTimeout(layoutRing, 60);
  setTimeout(layoutRing, 320);

  /* 调试用：index.html?page=1 直接打开指定页 */
  var sp = /[?&]page=(\d+)/.exec(location.search);
  if (sp) {
    var target = parseInt(sp[1], 10);
    if (target > 0 && target < pages.length) go(target);
  }
})();