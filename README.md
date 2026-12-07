# Quiddre Watch 1.0

安卓手表上的 Web 系统外壳：界面 100% 由 HTML + CSS 渲染，Java 只留一个 WebView 壳，
编译产物是普通 APK，体积 21 KB。

## 它能做到什么

- 自动识别屏幕形状：圆形 / 方形圆角 / 长条矩形，识别后 `clip-path` 按真实玻璃裁切
- 内容永远落在安全框里：圆表取内接正方形，方表取内缩矩形，字和按钮不会被圆角切掉
- 同一套 HTML 自动换布局：圆表用环形排布（6 个应用沿圆周均布），方表/长表自动切成 3×2 网格
- 识别不准时可在设置页手动锁定形状，选择写入 localStorage，重启仍生效
- 全屏沉浸、常亮、震动反馈、返回键回表盘

## 形状是怎么判定出来的

三级优先，越靠前越准：

1. 原生桥 `WatchBridge.getShape()`：读 `Configuration.isScreenRound()`，这是 Wear OS 自己上报的硬件属性，与型号无关
2. 屏幕宽高比推测：接近正方形按圆表处理，明显长条按矩形处理（没有原生桥时，比如在电脑浏览器里预览）
3. 用户手动指定：设置页四个按钮，兜底任何检测失败的情况

判定结果写到 `<html data-shape="...">`，CSS 用属性选择器切换整套布局，JS 只负责算圆环坐标和写 `--clip`。

## 目录

```
quiddre-watch/
├─ build-apk.ps1              一键编译（aapt2 + javac + d8 + apksigner，不需要 Gradle）
├─ build.bat                  双击版
├─ dist/QuiddreWatch-1.0.0.apk
├─ preview/                   三种形状的渲染预览图与预览页
└─ app/src/main/
   ├─ AndroidManifest.xml
   ├─ java/com/quiddre/watch/MainActivity.java   WebView 壳 + 形状/电量/震动桥
   ├─ res/                                    主题、图标
   └─ assets/www/
      ├─ index.html        四个页面：表盘 / 应用 / 通知 / 设置
      ├─ css/watch.css     裁切、安全框、两套布局
      └─ js/shape.js       形状探测
         js/app.js         时间、电量、翻页、圆环坐标
```

## 编译

需要：JDK 17、Android SDK（platform-34 + build-tools 34.0.0）。本机两者都已在
`C:\tools\jdk\jdk-17.0.21.1+2` 与 `C:\android-sdk`。

```
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1
```

或直接双击 `build.bat`。产物在 `dist\QuiddreWatch-1.0.0.apk`，debug 签名，可直接装。

## 装到手表

1. 手表打开开发者模式与 ADB 调试（Wear OS：设置 → 系统 → 关于 → 连点版本号）
2. 数据线或无线调试连上后：

```
adb install -r dist\QuiddreWatch-1.0.0.apk
```

3. 想让它直接当桌面：把 `AndroidManifest.xml` 里注释掉的 `HOME` intent-filter 打开，
   重新编译安装，然后在系统里选它为主屏幕。

## 边界

- Wear OS 本身是完整系统，任何 APK 都替换不了它。这个工程做的是"全屏 Web 系统外壳"，
  可以当桌面/启动器用，也可以只当一个覆盖全屏的应用。
- 手表内存小，WebView 冷启动约 1–2 秒，建议配常驻通知或桌面常驻来减少重载。
- 圆形判定依赖系统上报；个别杂牌全安卓手表不报 shape，会落到比例推测或手动指定。