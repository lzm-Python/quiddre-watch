# 在 GitHub 建 Release 并上传 APK
# 用法：$env:GH_TOKEN 放 repo 权限的 token，$env:VERSION 放版本号（如 1.1.0）

param(
    [string]$Owner = 'lzm-Python',
    [string]$Repo  = 'quiddre-watch',
    [string]$Version = $env:VERSION,
    [string]$Apk = ''
)

$ErrorActionPreference = 'Stop'
$Tok = $env:GH_TOKEN
if (-not $Tok) { throw '缺少 GH_TOKEN' }
if (-not $Version) { throw '缺少 VERSION' }

$Root = $PSScriptRoot
if (-not $Apk) { $Apk = Join-Path $Root "dist\QuiddreWatch-$Version.apk" }
if (-not (Test-Path $Apk)) { throw "找不到 APK: $Apk" }

$H = @{
    Authorization          = "token $Tok"
    'User-Agent'           = 'quiddre-watch'
    'Accept'               = 'application/vnd.github+json'
    'X-GitHub-Api-Version' = '2022-11-28'
}

$body = @{
    tag_name         = "v$Version"
    target_commitish = 'main'
    name             = "Quiddre Watch $Version"
    draft            = $false
    prerelease       = $false
    body             = @"
安卓手表 Web 系统外壳，界面 100% 由 HTML + CSS 渲染，Java 只做桥。

**1.3.0 新增**

- 熄屏省电：常亮改为可选（默认关），关掉后交给系统超时熄屏；熄屏时 JS 定时器全停
- 抬腕唤醒：读加速度计 z 轴姿态，0.9 秒内由非朝上翻到朝上即点亮屏幕，2 秒冷却防误触
- 天气：原生代网页请求 Open-Meteo（免 key），表盘多一行温度和天气图标，点开是详情面板
- 天气离线缓存 30 分钟，断网显示上次数据并标注"离线"
- 城市可切换：深圳 / 安陆 / 武汉 / 北京 / 上海，设置页点一下轮到下一个
- 屏幕分三档排版：大表（454 类）默认、320/360 一档、240 一档，避免小屏把内容挤爆

**一直有的**

- 自动识别手表形状：圆形 / 方形圆角 / 长条矩形，按真实玻璃裁切，内容收进安全框
- 圆表环形应用排布，方表与长条自动 3×2 网格，也可手动锁定
- 今日步数（TYPE_STEP_COUNTER 按天归零）与心率（TYPE_HEART_RATE）
- 全屏沉浸、震动反馈、返回键回表盘

安装：``adb install -r QuiddreWatch-$Version.apk``

系统要求：Android 6.0（API 23）以上。首次打开会申请身体传感器与活动识别权限；天气需要联网。
"@
} | ConvertTo-Json

$rel = Invoke-RestMethod -Uri "https://api.github.com/repos/$Owner/$Repo/releases" -Headers $H `
    -Method Post -Body $body -ContentType 'application/json' -TimeoutSec 60

Write-Host "Release: $($rel.html_url)  id=$($rel.id)"

$name = Split-Path $Apk -Leaf
$uploadUri = "https://uploads.github.com/repos/$Owner/$Repo/releases/$($rel.id)/assets?name=$name"
$asset = Invoke-RestMethod -Uri $uploadUri -Headers $H -Method Post `
    -ContentType 'application/vnd.android.package-archive' -InFile $Apk -TimeoutSec 300

Write-Host "附件: $($asset.name)  $($asset.size) 字节  state=$($asset.state)"
Write-Host "直链: $($asset.browser_download_url)"