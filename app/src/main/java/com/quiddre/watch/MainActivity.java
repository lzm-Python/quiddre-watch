package com.quiddre.watch;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 纯 WebView 外壳：界面 100% 由 assets/www 下的 HTML/CSS 渲染，
 * Java 只做这几件事：全屏、上报屏幕形状、读步数与心率、震动反馈、
 * 抬腕点亮/常亮开关、代网页请求天气（避开 file:// 的跨域限制）。
 */
public class MainActivity extends Activity implements SensorEventListener {

    private static final int REQ_SENSOR = 41;

    /* 抬腕检测：看设备坐标系 z 轴（屏幕法线方向）的加速度。
       手臂自然下垂或水平时 z 接近 0，抬手到胸前看表时 z 接近 +9.8。 */
    private static final float Z_UP = 6.5f;
    private static final float Z_DOWN = 3.2f;
    private static final long RAISE_WINDOW = 900L;
    private static final long RAISE_COOLDOWN = 2000L;

    private WebView web;
    private SensorManager sm;
    private Sensor stepSensor;
    private Sensor heartSensor;
    private Sensor accelSensor;

    private volatile int todaySteps = -1;
    private volatile int heartBpm = 0;
    private volatile int lastPushedSteps = -1;
    private volatile int lastPushedHeart = -1;
    private long lastPush = 0L;

    private long lastWakeAt = 0L;
    private long downAt = -1L;
    private boolean wasDown = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().setBackgroundDrawableResource(android.R.color.black);

        // 常亮是用户可选项，默认关：关掉后交给系统超时熄屏，抬腕再点亮
        if (getSharedPreferences("qw", MODE_PRIVATE).getBoolean("keep_on", false)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(false);
        s.setLoadWithOverviewMode(false);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(this), "WatchBridge");

        setContentView(web);
        web.loadUrl("file:///android_asset/www/index.html");

        goImmersive();
        initSensors();
        startRaiseWatch();
    }

    /* ---------- 传感器 ---------- */

    private void initSensors() {
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;

        stepSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        heartSensor = sm.getDefaultSensor(Sensor.TYPE_HEART_RATE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            java.util.ArrayList<String> need = new java.util.ArrayList<>();
            if (heartSensor != null && checkSelfPermission(Manifest.permission.BODY_SENSORS)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.BODY_SENSORS);
            }
            if (stepSensor != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    && checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)
                    != PackageManager.PERMISSION_GRANTED) {
                need.add(Manifest.permission.ACTIVITY_RECOGNITION);
            }
            if (!need.isEmpty()) {
                requestPermissions(need.toArray(new String[0]), REQ_SENSOR);
                return; // 授权回调里再注册
            }
        }
        listen();
    }

    private void listen() {
        if (sm == null) return;
        if (stepSensor != null) sm.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL);
        if (heartSensor != null) sm.registerListener(this, heartSensor, SensorManager.SENSOR_DELAY_NORMAL);
    }

    /** 加速度单独常驻，不跟着 onPause 注销，否则熄屏后抬腕就检测不到 */
    private void startRaiseWatch() {
        if (sm == null) return;
        accelSensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (accelSensor != null) {
            sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_SENSOR) listen();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        int type = e.sensor.getType();
        if (type == Sensor.TYPE_STEP_COUNTER) {
            todaySteps = computeTodaySteps((long) e.values[0]);
            pushSensors();
        } else if (type == Sensor.TYPE_HEART_RATE) {
            int v = Math.round(e.values[0]);
            if (v > 0 && v < 250) {
                heartBpm = v;
                pushSensors();
            }
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            checkRaise(e.values[2]);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** 从"不是朝上"在极短时间内翻到"朝上"才算抬腕，避免坐着晃手误亮 */
    private void checkRaise(float az) {
        long now = SystemClock.elapsedRealtime();
        if (az < Z_DOWN) {
            wasDown = true;
            downAt = now;
        } else if (az > Z_UP) {
            if (wasDown && downAt >= 0 && now - downAt <= RAISE_WINDOW
                    && now - lastWakeAt > RAISE_COOLDOWN) {
                lastWakeAt = now;
                wakeScreen();
            }
            wasDown = false;
            downAt = -1L;
        }
    }

    private void wakeScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return;
            if (pm.isInteractive()) return;
            PowerManager.WakeLock wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                            | PowerManager.ACQUIRE_CAUSES_WAKEUP
                            | PowerManager.ON_AFTER_RELEASE, "qw:raise");
            wl.setReferenceCounted(false);
            wl.acquire(8000);
        } catch (Exception ignored) {
        }
    }

    /** 步数传感器给的是开机累计值，这里换成"今天"的增量 */
    private int computeTodaySteps(long total) {
        try {
            SharedPreferences sp = getSharedPreferences("qw", MODE_PRIVATE);
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            String day = sp.getString("step_day", "");
            long base = sp.getLong("step_base", -1L);

            if (!today.equals(day) || base < 0 || total < base) {
                base = total;
                sp.edit().putString("step_day", today).putLong("step_base", base).apply();
            }
            long diff = total - base;
            return diff < 0 ? 0 : (int) diff;
        } catch (Exception ex) {
            return (int) total;
        }
    }

    /** 节流后推给网页 */
    private void pushSensors() {
        long now = System.currentTimeMillis();
        if (now - lastPush < 1200) return;
        if (todaySteps == lastPushedSteps && heartBpm == lastPushedHeart) return;
        lastPush = now;
        lastPushedSteps = todaySteps;
        lastPushedHeart = heartBpm;
        final int s = todaySteps;
        final int h = heartBpm;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript(
                            "window.__sensors && window.__sensors(" + s + "," + h + ")", null);
                }
            }
        });
    }

    /* ---------- 窗口 ---------- */

    private void goImmersive() {
        Window w = getWindow();
        View d = w.getDecorView();
        d.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        d.setOnSystemUiVisibilityChangeListener(new View.OnSystemUiVisibilityChangeListener() {
            @Override
            public void onSystemUiVisibilityChange(int visibility) {
                if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) goImmersive();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        goImmersive();
        if (web != null) {
            web.onResume();
            web.evaluateJavascript("window.__power && window.__power(true)", null);
        }
        listen();
        startRaiseWatch();
    }

    @Override
    protected void onPause() {
        // 只注销耗电的步数/心率，加速度留着，熄屏后还能等抬腕
        if (sm != null) {
            if (stepSensor != null) sm.unregisterListener(this, stepSensor);
            if (heartSensor != null) sm.unregisterListener(this, heartSensor);
        }
        if (web != null) {
            web.evaluateJavascript("window.__power && window.__power(false)", null);
            web.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (sm != null) sm.unregisterListener(this);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (web != null) {
            web.evaluateJavascript("window.__watchBack && window.__watchBack()", null);
        }
    }

    /** 暴露给 JS 的原生能力 */
    public class Bridge {
        private final MainActivity act;

        Bridge(MainActivity a) {
            this.act = a;
        }

        /** 屏幕真实形状：圆/方、尺寸(dp)、密度、系统栏内缩、API 级别 */
        @JavascriptInterface
        public String getShape() {
            try {
                Configuration c = act.getResources().getConfiguration();
                DisplayMetrics dm = act.getResources().getDisplayMetrics();

                boolean round = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    round = c.isScreenRound();
                }

                int w = Math.round(dm.widthPixels / dm.density);
                int h = Math.round(dm.heightPixels / dm.density);

                JSONObject insets = new JSONObject();
                insets.put("top", 0);
                insets.put("bottom", 0);
                insets.put("left", 0);
                insets.put("right", 0);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    WindowInsets wi = act.getWindow().getDecorView().getRootWindowInsets();
                    if (wi != null) {
                        insets.put("top", Math.round(wi.getSystemWindowInsetTop() / dm.density));
                        insets.put("bottom", Math.round(wi.getSystemWindowInsetBottom() / dm.density));
                        insets.put("left", Math.round(wi.getSystemWindowInsetLeft() / dm.density));
                        insets.put("right", Math.round(wi.getSystemWindowInsetRight() / dm.density));
                    }
                }

                JSONObject o = new JSONObject();
                o.put("round", round);
                o.put("w", w);
                o.put("h", h);
                o.put("density", dm.densityDpi);
                o.put("api", Build.VERSION.SDK_INT);
                o.put("stepSensor", act.stepSensor != null);
                o.put("heartSensor", act.heartSensor != null);
                o.put("accel", act.accelSensor != null);
                o.put("insets", insets);
                return o.toString();
            } catch (Exception e) {
                return "{\"round\":false,\"w\":0,\"h\":0,\"density\":0,\"api\":0,"
                        + "\"stepSensor\":false,\"heartSensor\":false,\"accel\":false,"
                        + "\"insets\":{\"top\":0,\"bottom\":0,\"left\":0,\"right\":0}}";
            }
        }

        @JavascriptInterface
        public int getBattery() {
            try {
                BatteryManager bm = (BatteryManager) act.getSystemService(Context.BATTERY_SERVICE);
                if (bm == null) return -1;
                return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            } catch (Exception e) {
                return -1;
            }
        }

        /** 今日步数，-1 表示读不到 */
        @JavascriptInterface
        public int getSteps() {
            return act.todaySteps;
        }

        /** 心率 bpm，0 表示还没测到 */
        @JavascriptInterface
        public int getHeart() {
            return act.heartBpm;
        }

        @JavascriptInterface
        public void tap() {
            try {
                Vibrator v = (Vibrator) act.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.vibrate(12);
            } catch (Exception ignored) {
            }
        }

        /** 常亮开关：true 一直亮，false 交给系统熄屏 + 抬腕点亮 */
        @JavascriptInterface
        public void setKeepOn(final boolean on) {
            act.getSharedPreferences("qw", MODE_PRIVATE).edit()
                    .putBoolean("keep_on", on).apply();
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (on) {
                        act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    } else {
                        act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    }
                }
            });
        }

        /**
         * 代网页请求天气。走原生 HTTP 是为了绕开 file:// 页面的跨域限制，
         * 也避免 Wear OS 2 的老 WebView 不支持 fetch。
         * 结果异步回推到 window.__weather(obj) 或 window.__weatherFail(msg)。
         */
        @JavascriptInterface
        public void requestWeather(final double lat, final double lon) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String body = null;
                    try {
                        String u = "https://api.open-meteo.com/v1/forecast"
                                + "?latitude=" + lat + "&longitude=" + lon
                                + "&current=temperature_2m,relative_humidity_2m,"
                                + "apparent_temperature,weather_code,wind_speed_10m"
                                + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                                + "&timezone=auto&forecast_days=1";
                        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                        c.setConnectTimeout(7000);
                        c.setReadTimeout(7000);
                        c.setRequestProperty("User-Agent", "QuiddreWatch/1.3.0");
                        if (c.getResponseCode() == 200) {
                            InputStream in = c.getInputStream();
                            ByteArrayOutputStream bo = new ByteArrayOutputStream();
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                            in.close();
                            body = bo.toString("UTF-8");
                            bo.close();
                        }
                        c.disconnect();
                    } catch (Exception ignored) {
                    }

                    final String b = body;
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (act.web == null) return;
                            if (b == null) {
                                act.web.evaluateJavascript(
                                        "window.__weatherFail && window.__weatherFail('network')", null);
                                return;
                            }
                            // JSON 本身是合法 JS 字面量，转义掉行分隔符即可直接传
                            String js = "window.__weather && window.__weather("
                                    + b.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                                    + ")";
                            act.web.evaluateJavascript(js, null);
                        }
                    });
                }
            }).start();
        }
    }
}
