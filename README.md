# Quiddre Watch 1.2

安卓手表上的 Web 系统外壳：界面 100% 由 HTML + CSS 渲染，Java 只留一个 WebView 壳，
编译产物是普通 APK，体积 25 KB。

## 它能做到什么

- 自动识别屏幕形状：圆形 / 方形圆角 / 长条矩形，按真实玻璃裁切，内容收进安全框
- 圆表用环形排布（6 个应用沿圆周均布），方表 / 长表自动切成 3×2 网格
- 读今日步数（`TYPE_STEP_COUNTER`，按天归零）与心率（`TYPE_HEART_RATE`）
- 全屏沉浸、常亮、震动反馈、返回键回表盘
- 识别不准时可在设置页手动锁定形状，写 localStorage，重启仍生效
- 注册了 HOME intent，在允许替换桌面的 ROM 上可以设成默认主屏

## 形状是怎么判定出来的

三级优先，越靠前越准：

1. 原生桥 `WatchBridge.getShape()`：读 `Configuration.isScreenRound()`，这是系统自己上报的硬件属性，与型号无关
2. 屏幕宽高比推测：接近正方形按圆表处理，明显长条按矩形处理（没有原生桥时，比如在电脑浏览器里预览）
3. 用户手动指定：设置页四个按钮，兜底任何检测失败的情况

判定结果写到 `<html data-shape="...">`，CSS 用属性选择器切换整套布局，JS 只负责算圆环坐标和写 `--radius`。

## 兼容性：为什么不用 clip-path

Wear OS 2（Android 7.1 / API 25）这类机器的 WebView 停在 Chrome 60 上下，不认识
`inset` 简写、flex 的 `gap`、`clip-path: inset(... round ...)`。所以整套样式只用
`border-radius` + `flex` + 绝对定位 + `vmin` 这些 Chrome 50 就已支持的写法，避开了新特性。
（老 WebView 上没法在这个环境里跑真机验证，这一版是按特性支持表逐条对齐的。）

有原生桥时用 `isScreenRound()`；没有就用宽高比；再不行让用户点一下。三步都不依赖具体型号。

## 华为 Watch 2 怎么上机

先认清一件事：**能刷机，但刷不进这个工程。** 它 bootloader 可以解锁（`fastboot oem unlock`），
社区有 TWRP 和 LineageOS 15.1 的包，还有 AsteroidOS；但 AsteroidOS 是 Linux + Qt，跑不了 APK，
LineageOS 那版本质还是安卓手表系统，装完照样要侧载这里的 APK。本工程始终是一个应用，不是固件。

两条路，按需要选：

- 保守：保持 Wear OS 2.0，侧载 APK。功能最全（抬手亮屏、手势都在），但顶不掉官方桌面
- 激进：刷 LineageOS 15.1 拿到完整安卓和 root，再侧载，然后设成默认主屏，观感接近系统

侧载（手表先开 ADB 调试，USB 或无线都行）：

```
adb install -r QuiddreWatch-1.2.0.apk
```

设默认桌面：`设置 → 应用 → 默认应用 → 主屏幕`，选 Quiddre Watch。Wear OS 2 的官方桌面
一般不允许第三方接管，这一步在 LineageOS 上才生效。

## 目录

```
quiddre-watch/
├─ build-apk.ps1              一键编译（aapt2 + javac + d8 + apksigner，不需要 Gradle）
├─ build.bat                  双击版
├─ publish-github.ps1         用 Contents API 推源码（读 $env:GH_TOKEN）
├─ publish-release.ps1        建 Release 并上传 APK（读 $env:GH_TOKEN）
├─ dist/QuiddreWatch-1.2.0.apk
├─ preview/                   三种形状的渲染预览图与预览页
└─ app/src/main/
   ├─ AndroidManifest.xml
   ├─ java/com/quiddre/watch/MainActivity.java   WebView 壳 + 形状/电量/步数/心率/震动桥
   ├─ res/                                    主题、图标
   └─ assets/www/
      ├─ index.html        四个页面：表盘 / 应用 / 通知 / 设置
      ├─ css/watch.css     裁切、安全框、两套布局
      └─ js/shape.js       形状探测
         js/app.js         时间、电量、步数心率、翻页、圆环坐标
```

## 编译

需要 JDK 17、Android SDK（platform-34 + build-tools 34.0.0）。

```
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1
```

或双击 `build.bat`。产物在 `dist\QuiddreWatch-1.2.0.apk`，debug 签名，可直接装。

## 边界

- 不是手表系统，替换不了 Wear OS，也刷不进固件
- 没有 `WatchFaceService`，息屏后不会以表盘形式常显
- 读不到手机通知，没有消息同步
- 应用页里心率 / 天气 / 计时 / 音乐四个图标是占位，点了只跳到通知页
- WebView 冷启动在 Wear 2100 这类芯片上约 1–3 秒