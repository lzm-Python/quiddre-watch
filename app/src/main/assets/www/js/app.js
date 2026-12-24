/* 交互与数据：时间、电量、翻页、应用环坐标、步数心率、天气、省电 */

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

  /* 圆表：6 个应用沿圆周均布；方表由 CSS flex 接管，这里清空坐标 */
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

  /* ---------- 天气 ----------
     Open-Meteo 免费、免 key。请求由原生桥发出，绕开 file:// 的跨域限制，
     JS 只负责解析和画。 */

  var CITIES = [
    { n: '深圳', lat: 22.5431, lon: 114.0579 },
    { n: '安陆', lat: 31.2575, lon: 113.6886 },
    { n: '武汉', lat: 30.5928, lon: 114.3055 },
    { n: '北京', lat: 39.9042, lon: 116.4074 },
    { n: '上海', lat: 31.2304, lon: 121.4737 }
  ];
  var WKEY = 'qw.weather';
  var CKEY = 'qw.city';
  var KKEY = 'qw.keepon';
  var W_TTL = 30 * 60 * 1000;

  var wxLine = document.getElementById('wxLine');
  var wxTextEl = document.getElementById('wxText');
  var wxSheet = document.getElementById('wxSheet');
  var wxCityEl = document.getElementById('wxCity');
  var wxWhenEl = document.getElementById('wxWhen');
  var wxTempEl = document.getElementById('wxTemp');
  var wxDescEl = document.getElementById('wxDesc');
  var wxFeelsEl = document.getElementById('wxFeels');
  var wxHumEl = document.getElementById('wxHum');
  var wxRangeEl = document.getElementById('wxRange');
  var wxRefreshBtn = document.getElementById('wxRefresh');
  var wxCloseBtn = document.getElementById('wxClose');
  var sCity = document.getElementById('sCity');
  var cityRow = document.getElementById('cityRow');
  var swKeep = document.getElementById('swKeep');

  function wxKind(code) {
    if (code === 0 || code === 1) return 'sun';
    if (code === 2 || code === 3) return 'cloud';
    if (code === 45 || code === 48) return 'cloud';
    if (code >= 51 && code <= 57) return 'rain';
    if (code >= 61 && code <= 67) return 'rain';
    if (code >= 71 && code <= 77) return 'snow';
    if (code >= 80 && code <= 82) return 'rain';
    if (code >= 85 && code <= 86) return 'snow';
    if (code >= 95) return 'rain';
    return 'cloud';
  }

  function wxShort(code) {
    var k = wxKind(code);
    if (k === 'sun') return '晴';
    if (k === 'snow') return '雪';
    if (k === 'rain') return code >= 95 ? '雷雨' : '雨';
    return code === 3 ? '阴' : '多云';
  }

  function wxLong(code) {
    var m = {
      0: '晴', 1: '晴间多云', 2: '多云', 3: '阴',
      45: '雾', 48: '雾凇',
      51: '轻微毛雨', 53: '毛毛雨', 55: '浓毛雨', 56: '冻毛雨', 57: '冻毛雨',
      61: '小雨', 63: '中雨', 65: '大雨', 66: '冻雨', 67: '强冻雨',
      71: '小雪', 73: '中雪', 75: '大雪', 77: '米雪',
      80: '小阵雨', 81: '阵雨', 82: '强阵雨', 85: '小阵雪', 86: '阵雪',
      95: '雷阵雨', 96: '雷阵雨伴冰雹', 99: '强雷暴伴冰雹'
    };
    return m[code] || '未知天气';
  }

  function cityIdx() {
    var i = 0;
    try { i = parseInt(localStorage.getItem(CKEY) || '0', 10) || 0; } catch (e) {}
    if (i < 0 || i >= CITIES.length) i = 0;
    return i;
  }

  function loadWx() {
    try {
      var raw = localStorage.getItem(WKEY);
      return raw ? JSON.parse(raw) : null;
    } catch (e) { return null; }
  }

  function saveWx(w) {
    try { localStorage.setItem(WKEY, JSON.stringify(w)); } catch (e) {}
  }

  function hhmm(ms) {
    var d = new Date(ms);
    return pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function paintWx(w, tag) {
    var ok = w && typeof w.temp === 'number';
    var k = ok ? wxKind(w.code) : 'none';

    if (wxLine) wxLine.setAttribute('data-k', k);
    if (wxTextEl) {
      wxTextEl.textContent = !ok
        ? (tag === '离线' ? '离线' : '--°')
        : (w.temp + '° ' + wxShort(w.code));
    }
    if (wxCityEl) wxCityEl.textContent = CITIES[ok ? w.ci : cityIdx()].n;

    if (!ok) {
      if (wxWhenEl) wxWhenEl.textContent = '--';
      if (wxTempEl) wxTempEl.textContent = '--°';
      if (wxDescEl) wxDescEl.textContent = tag === '离线' ? '离线，保留上次数据' : '暂无数据';
      if (wxFeelsEl) wxFeelsEl.textContent = '--°';
      if (wxHumEl) wxHumEl.textContent = '--%';
      if (wxRangeEl) wxRangeEl.textContent = '--';
      return;
    }

    if (wxWhenEl) wxWhenEl.textContent = hhmm(w.t) + (tag ? ' · ' + tag : '');
    if (wxTempEl) wxTempEl.textContent = w.temp + '°';
    if (wxDescEl) wxDescEl.textContent = wxLong(w.code);
    if (wxFeelsEl) wxFeelsEl.textContent = (typeof w.feels === 'number' ? w.feels : '--') + '°';
    if (wxHumEl) wxHumEl.textContent = (typeof w.hum === 'number' ? w.hum : '--') + '%';
    if (wxRangeEl) {
      wxRangeEl.textContent =
        (typeof w.lo === 'number' ? w.lo : '--') + '° / ' +
        (typeof w.hi === 'number' ? w.hi : '--') + '°';
    }
  }

  function refreshWx(force) {
    var ci = cityIdx();
    var w = loadWx();
    var fresh = w && w.ci === ci && (Date.now() - w.t) < W_TTL;

    if (w) paintWx(w, fresh ? '' : '缓存');

    if (fresh && !force) return;

    var br = window.WatchBridge;
    if (!br || typeof br.requestWeather !== 'function') {
      if (!w) paintWx(null, '离线');
      return;
    }
    try { br.requestWeather(CITIES[ci].lat, CITIES[ci].lon); } catch (e) {}
  }

  window.__weather = function (o) {
    try {
      var c = o.current || {};
      var d = o.daily || {};
      var hiArr = d.temperature_2m_max || [];
      var loArr = d.temperature_2m_min || [];
      var hi = typeof hiArr[0] === 'number' ? hiArr[0] : null;
      var lo = typeof loArr[0] === 'number' ? loArr[0] : null;
      var temp = Math.round(c.temperature_2m);
      if (typeof temp !== 'number' || isNaN(temp)) return;

      var w = {
        t: Date.now(),
        ci: cityIdx(),
        temp: temp,
        code: c.weather_code,
        feels: Math.round(c.apparent_temperature),
        hum: Math.round(c.relative_humidity_2m),
        hi: hi === null ? null : Math.round(hi),
        lo: lo === null ? null : Math.round(lo)
      };
      saveWx(w);
      paintWx(w, '');
    } catch (e) {}
  };

  window.__weatherFail = function () {
    var w = loadWx();
    paintWx(w, '离线');
  };

  function openWx() {
    if (!wxSheet) return;
    haptic();
    wxSheet.classList.add('on');
    refreshWx(false);
  }

  function closeWx() {
    if (wxSheet) wxSheet.classList.remove('on');
  }

  /* ---------- 常亮开关 ---------- */
  var keepOn = false;
  try { keepOn = localStorage.getItem(KKEY) === '1'; } catch (e) {}

  function applyKeep() {
    if (swKeep) swKeep.setAttribute('data-on', keepOn ? '1' : '0');
    try {
      if (window.WatchBridge && typeof WatchBridge.setKeepOn === 'function') {
        WatchBridge.setKeepOn(keepOn);
      }
    } catch (e) {}
  }

  /* ---------- 定时器：熄屏时全停，亮屏再起 ---------- */
  var clockT = 0, battT = 0, sensT = 0;

  function startTimers() {
    if (clockT) return;
    clockT = setInterval(tick, 1000);
    battT = setInterval(battery, 20000);
    sensT = setInterval(pollSensors, 5000);
  }

  function stopTimers() {
    if (clockT) { clearInterval(clockT); clockT = 0; }
    if (battT) { clearInterval(battT); battT = 0; }
    if (sensT) { clearInterval(sensT); sensT = 0; }
  }

  window.__power = function (on) {
    if (on) {
      startTimers();
      tick();
      battery();
      pollSensors();
      refreshWx(false);
    } else {
      stopTimers();
    }
  };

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
      if (wxSheet && wxSheet.classList.contains('on')) return;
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
    else if (app === 'weather') openWx();
    else if (app === 'heart' || app === 'timer' || app === 'music') go(2);
  });

  /* 表盘点天气行 */
  if (wxLine) {
    wxLine.addEventListener('click', function (e) {
      e.stopPropagation();
      openWx();
    });
  }

  /* 天气面板 */
  if (wxSheet) {
    wxSheet.addEventListener('click', function (e) {
      if (e.target === wxSheet) closeWx();
    });
  }
  if (wxCloseBtn) {
    wxCloseBtn.addEventListener('click', function (e) {
      e.stopPropagation();
      haptic();
      closeWx();
    });
  }
  if (wxRefreshBtn) {
    wxRefreshBtn.addEventListener('click', function (e) {
      e.stopPropagation();
      haptic();
      wxRefreshBtn.textContent = '刷新中';
      refreshWx(true);
      setTimeout(function () { wxRefreshBtn.textContent = '刷新'; }, 1500);
    });
  }

  /* 换城市：点一下轮到下一个 */
  if (cityRow) {
    cityRow.addEventListener('click', function () {
      var i = (cityIdx() + 1) % CITIES.length;
      try { localStorage.setItem(CKEY, i); } catch (e) {}
      if (sCity) sCity.textContent = CITIES[i].n;
      haptic();
      refreshWx(true);
    });
  }

  if (sCity) sCity.textContent = CITIES[cityIdx()].n;

  /* 常亮开关 */
  if (swKeep) {
    swKeep.addEventListener('click', function () {
      keepOn = !keepOn;
      try { localStorage.setItem(KKEY, keepOn ? '1' : '0'); } catch (e) {}
      applyKeep();
      haptic();
    });
  }

  /* 形状校准按钮 */
  document.addEventListener('click', function (e) {
    var b = e.target.closest ? e.target.closest('[data-force]') : null;
    if (!b) return;
    haptic();
    window.Shape.set(b.getAttribute('data-force'));
    setTimeout(layoutRing, 60);
  });

  /* 返回键：先关天气面板，再回表盘 */
  window.__watchBack = function () {
    if (wxSheet && wxSheet.classList.contains('on')) { closeWx(); return; }
    if (idx !== 0) go(0);
  };

  /* 熄屏/亮屏 */
  document.addEventListener('visibilitychange', function () {
    if (document.hidden) {
      stopTimers();
    } else {
      startTimers();
      tick();
      battery();
      pollSensors();
      refreshWx(false);
    }
  }, false);

  window.addEventListener('resize', function () {
    setTimeout(layoutRing, 160);
  }, { passive: true });

  /* 预览用：index.html?demo=1 塞一份假天气，方便截图 */
  if (/[?&]demo=1/.test(location.search)) {
    saveWx({ t: Date.now(), ci: 0, temp: 22, code: 2, feels: 24, hum: 68, hi: 27, lo: 17 });
  }
  /* 预览用：?wx=1 直接把天气面板打开 */
  if (/[?&]wx=1/.test(location.search)) {
    setTimeout(openWx, 200);
  }

  tick();
  battery();
  pollSensors();
  applyKeep();
  refreshWx(false);
  startTimers();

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
