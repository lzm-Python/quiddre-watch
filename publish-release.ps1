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
安卓手表 Web 系统外壳，界面 100% 由 HTML + CSS 渲染。

- 自动识别手表形状：圆形 / 方形圆角 / 长条矩形，按真实玻璃裁切，内容收进安全框
- 圆形表自动用环形应用排布，方形与长条自动切成 3×2 网格
- 自动读取今日步数（TYPE_STEP_COUNTER，按天归零）与心率（TYPE_HEART_RATE）
- 全屏沉浸、常亮、震动反馈、返回键回表盘
- 体积 21 KB，零第三方依赖，不用 Gradle 也能编译

安装：``adb install -r QuiddreWatch-$Version.apk``

系统要求：Android 6.0（API 23）以上，手表或手机均可安装。首次打开会申请身体传感器与活动识别权限。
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