# Quiddre Watch 1.3

安卓手表上的 Web 系统外壳：界面 100% 由 HTML + CSS 渲染，Java 只留一个 WebView 壳，
编译产物是普通 APK，体积 25 KB。

## 它能做到什么

- 自动识别屏幕形状：圆形 / 方形圆角 / 长条矩形，按真实玻璃裁切，内容收进安全框
- 圆表用环形排布（6 个应用沿圆周均布），方表 / 长表自动切成 3×2 网格
- 屏幕分三档排版：大表（454 一类）、320/360、240；小屏自动收紧字号，不靠型号判断
- 读今日步数（`TYPE_STEP_COUNTER`，按天归零）与心率（`TYPE_HEART_RATE`）
- 熄屏省电 + 抬腕唤醒：常亮可选，默认关；熄屏时 JS 定时器全停
- 天气：表盘一行温度加图标，点开是详情面板，支持五个城市切换、离线缓存
- 全屏沉浸、震动反馈、返回键回表盘（打开了天气面板时先关面板）
- 识别不准时可在设置页手动锁定形状，写 localStorage，重启仍生效
- 注册了 HOME intent，在允许替换桌面的 ROM 上可以设成默认主屏

## 形状是怎么判定出来的

三级优先，越靠前越准：

1. 原生桥 `WatchBridge.getShape()`：读 `Configuration.isScreenRound()`，这是系统自己上报的硬件属性，与型号无关
2. 屏幕宽高比推测：接近正方形按圆表处理，明显长条按矩形处理（没有原生桥时，比如在电脑浏览器里预览）
3. 用户手动指定：设置页四个按钮，兜底任何检测失败的情况

判定结果写到 `<html data-shape="...">`，CSS 用属性选择器切换整套布局，JS 只负责算圆环坐标和写 `--radius`。
短边小于 300 打 `data-size="xs"`，300–400 打 `s`，其余是默认档，三档各有一套字号。

## 熄屏与抬腕

常亮默认是关的——手表一直亮着比什么都费电。关掉后系统按自己的超时熄屏，
熄屏时 `onPause` 会把 JS 的时钟、电量、传感器轮询三个定时器全停，亮屏再由 `onResume` 拉起。

抬腕靠读加速度计的 z 轴（屏幕法线方向）：手臂自然下垂或水平时 z 接近 0，抬到胸前看表时接近 +9.8。
判定要求"0.9 秒内从小于 3.2 翻到大于 6.5"，再加 2 秒冷却，避免坐着晃手误亮。
唤醒用 `ACQUIRE_CAUSES_WAKEUP` 的 WakeLock 亮 8 秒。

加速度监听是常驻注册的，不跟 `onPause` 注销，否则熄屏后就检测不到抬腕了。

## 天气

数据来自 Open-Meteo，免 key、免注册。请求由原生 `HttpURLConnection` 发出，不走网页的 `fetch`——
`file://` 页面的跨域请求会被拦，Wear OS 2 的老 WebView 也未必支持 fetch。原生拿到 JSON 后
`evaluateJavascript` 传给 `window.__weather(...)`，JS 只做解析和渲染。

缓存 30 分钟写在 localStorage；断网时显示上次数据并标"离线"。
城市列表写死在 `app.js`（深圳 / 安陆 / 武汉 / 北京 / 上海），设置页点一下轮到下一个。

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
adb install -r QuiddreWatch-1.3.0.apk
```

设默认桌面：`设置 → 应用 → 默认应用 → 主屏幕`，选 Quiddre Watch。Wear OS 2 的官方桌面
一般不允许第三方接管，这一步在 LineageOS 上才生效。

小天才这类儿童手表 ADB 默认关着、系统限制第三方安装，插上电脑 `adb devices` 也是空的，
不是线的问题，是门锁着。本工程那类机器上只能走后门，见对话记录。

## 目录

```
quiddre-watch/
├─ build-apk.ps1              一键编译（aapt2 + javac + d8 + apksigner，不需要 Gradle）
├─ build.bat                  双击版
├─ publish-github.ps1         用 Contents API 推源码（读 $env:GH_TOKEN）
├─ publish-release.ps1        建 Release 并上传 APK（读 $env:GH_TOKEN）
├─ dist/QuiddreWatch-1.3.0.apk
├─ preview/                   多尺寸对照页与渲染预览图
└─ app/src/main/
   ├─ AndroidManifest.xml
   ├─ java/com/quiddre/watch/MainActivity.java   WebView 壳 + 形状/电量/步数/心率/震动/抬腕/天气桥
   ├─ res/                                    主题、图标
   └─ assets/www/
      ├─ index.html        四个页面：表盘 / 应用 / 通知 / 设置，外加天气覆盖层
      ├─ css/watch.css     裁切、安全框、两套布局、三档字号、天气面板
      └─ js/shape.js       形状探测与字号分档
         js/app.js         时间、电量、步数心率、天气、翻页、圆环坐标、定时器开关
```

## 编译

需要 JDK 17、Android SDK（platform-34 + build-tools 34.0.0）。

**必须用 `pwsh`（PowerShell 7），不要用 `powershell`（5.1）**，后者解析中文脚本会报一堆语法错。

```
pwsh -NoProfile -File .\build-apk.ps1
```

产物在 `dist\QuiddreWatch-1.3.0.apk`，debug 签名，可直接装。

## 权限

`VIBRATE`、`BODY_SENSORS`、`ACTIVITY_RECOGNITION`、`WAKE_LOCK`、`INTERNET`。
前三个第一次打开会弹窗；后两个是普通权限，装了就给。

## 边界

- 不是手表系统，替换不了 Wear OS，也刷不进固件
- 没有 `WatchFaceService`，系统自带的息屏常显表盘管不到；抬腕是自己实现的，靠加速度计
- 读不到手机通知，没有消息同步
- 应用页里心率 / 计时 / 音乐三个图标仍是占位，点了跳到通知页；天气已接上
- WebView 冷启动在 Wear 2100 这类芯片上约 1–3 秒
