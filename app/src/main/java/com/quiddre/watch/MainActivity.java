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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 纯 WebView 外壳：界面 100% 由 assets/www 下的 HTML/CSS 渲染，
 * Java 只做四件事：全屏常亮、上报屏幕形状、读步数与心率、震动反馈。
 */
public class MainActivity extends Activity implements SensorEventListener {

    private static final int REQ_SENSOR = 41;

    private WebView web;
    private SensorManager sm;
    private Sensor stepSensor;
    private Sensor heartSensor;

    private volatile int todaySteps = -1;
    private volatile int heartBpm = 0;
    private volatile int lastPushedSteps = -1;
    private volatile int lastPushedHeart = -1;
    private long lastPush = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setBackgroundDrawableResource(android.R.color.black);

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

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_SENSOR) listen();
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_STEP_COUNTER) {
            todaySteps = computeTodaySteps((long) e.values[0]);
            pushSensors();
        } else if (e.sensor.getType() == Sensor.TYPE_HEART_RATE) {
            int v = Math.round(e.values[0]);
            if (v > 0 && v < 250) {
                heartBpm = v;
                pushSensors();
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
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
        if (web != null) web.onResume();
        listen();
    }

    @Override
    protected void onPause() {
        if (sm != null) sm.unregisterListener(this);
        if (web != null) web.onPause();
        super.onPause();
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
                o.put("insets", insets);
                return o.toString();
            } catch (Exception e) {
                return "{\"round\":false,\"w\":0,\"h\":0,\"density\":0,\"api\":0,"
                        + "\"stepSensor\":false,\"heartSensor\":false,"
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
    }
}