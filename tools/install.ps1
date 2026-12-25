#Requires -Version 5.1
<#
.SYNOPSIS
    一键编译 + 安装到手机（真机 / 模拟器都行），Windows PowerShell 版，对应 tools/install.sh。

.DESCRIPTION
    用法：
      .\tools\install.ps1                       # 默认 debug：完整构建 -> 安装 -> 拉起
      .\tools\install.ps1 -Release              # release：插件编成字节码，完整构建 -> 安装
      .\tools\install.ps1 -Release -BuildOnly   # 只构建 release APK，不碰手机
      .\tools\install.ps1 -s 998f7aff           # 指定设备（同时连着模拟器和真机时必须指定）
      .\tools\install.ps1 -NoPrebuild           # 跳过 Rust .so / 插件资源，只跑 Gradle（只改了 Kotlin 时用）
      .\tools\install.ps1 -NoBuild              # 跳过全部编译，直接装现有 APK
      .\tools\install.ps1 -NoLaunch             # 装完不拉起 App
      .\tools\install.ps1 -Log                  # 装完清一次 logcat 并跟本应用进程日志（Ctrl-C 退出）
      .\tools\install.ps1 -Help                 # 显示本帮助

    也接受 install.sh 的 GNU 风格参数（--release / --build-only / --no-prebuild /
    --no-build / --no-launch / --log / --serial <设备号> / -s <设备号> / -h）。

    当前构建链（和老版本不同，别漏步）：
      1. android-lua/build.sh        交叉编译 Rust/mlua 引擎 -> app/src/main/jniLibs/<abi>/*.so
      2. tools/build_plugins.py      debug 复制源码 / release 用 luac54 编 main.luac
      3. gradlew.bat assembleDebug / assembleRelease 打包
    release 第 2 步需要 luac54（cargo build --release --bin luac54 --offline），脚本会自动构建。

    Windows 上的两个坑，脚本已经替你处理：
      1. 系统 JDK 22 不能用来跑 Gradle，优先用 Android Studio 自带的 jbr；
      2. Git Bash 会把 /data/local/tmp 这类参数改写成 Windows 路径，所以全程设 MSYS_NO_PATHCONV=1；
         而 cargo 在 Git Bash 里又需要 Windows 风格的 TMP/TEMP，因此显式用 cygpath -m 写回去。
#>

# ---- 参数与常量 ----

param(
    [string] $Serial = "",
    [switch] $Release,
    [switch] $BuildOnly,
    [switch] $NoPrebuild,
    [switch] $NoBuild,
    [switch] $NoLaunch,
    [switch] $Log,
    [switch] $Help,
    # PowerShell 无法直接声明 --xxx 形式的参数，统一收进来再归一化
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]] $Extra = @()
)

$ErrorActionPreference = "Continue"  # 原生命令靠 $LASTEXITCODE 判断，别让 stderr 变成终止异常
$Root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "..")).Path
$Pkg = "com.rabbitc.aicompanion"
$Launcher = "$Pkg/.ui.onboarding.SplashActivity"

function say([string] $Text) { Write-Host "==> $Text" -ForegroundColor Cyan }
function warn([string] $Text) { Write-Host "!!  $Text" -ForegroundColor Yellow }
function die([string] $Text, [int] $Code = 1) {
    [Console]::Error.WriteLine("xx  $Text")
    exit $Code
}

function Show-Usage {
    @'
==> 用法：
  .\tools\install.ps1                       # 默认 debug：完整构建 -> 安装 -> 拉起
  .\tools\install.ps1 -Release              # release：插件编成字节码，完整构建 -> 安装
  .\tools\install.ps1 -Release -BuildOnly   # 只构建 release APK，不碰手机
  .\tools\install.ps1 -s 998f7aff           # 指定设备（同时连着模拟器和真机时必须指定）
  .\tools\install.ps1 -NoPrebuild           # 跳过 Rust .so / 插件资源，只跑 Gradle
  .\tools\install.ps1 -NoBuild              # 跳过全部编译，直接装现有 APK
  .\tools\install.ps1 -NoLaunch             # 装完不拉起 App
  .\tools\install.ps1 -Log                  # 装完清一次 logcat 并跟本应用进程日志（Ctrl-C 退出）
  .\tools\install.ps1 -Help                 # 显示本帮助
  同时兼容 install.sh 的 --release / --build-only / --no-prebuild / --no-build /
  --no-launch / --log / --serial <设备号> / -s <设备号> / -h
'@ | Write-Host
}

# ---- 1. 参数归一化：同时支持 PowerShell 风格与 install.sh 风格 ----

for ($i = 0; $i -lt $Extra.Count; $i++) {
    $arg = $Extra[$i]
    switch ($arg) {
        "--release"     { $Release = $true; continue }
        "--debug"       { $Release = $false; continue }
        "-Debug"        { $Release = $false; continue }
        "--build-only"  { $BuildOnly = $true; continue }
        "--no-prebuild" { $NoPrebuild = $true; continue }
        "--no-build"    { $NoBuild = $true; continue }
        "--no-launch"   { $NoLaunch = $true; continue }
        "--log"         { $Log = $true; continue }
        "-h"            { $Help = $true; continue }
        "--help"        { $Help = $true; continue }
        { $_ -eq "-s" -or $_ -eq "--serial" } {
            if ($i + 1 -ge $Extra.Count) { die "缺少设备号" 2 }
            $Serial = $Extra[++$i]
            continue
        }
        default { die "未知参数：$arg" 2 }
    }
}

if ($Help) { Show-Usage; exit 0 }

$DoBuild = -not $NoBuild
$DoPrebuild = -not $NoPrebuild
$DoLaunch = -not $NoLaunch
$BuildType = if ($Release) { "release" } else { "debug" }
$ApkRel = if ($Release) {
    "app\build\outputs\apk\release\app-release.apk"
} else {
    "app\build\outputs\apk\debug\app-debug.apk"
}

# ---- 2. 工具定位：JDK / Git Bash / Python ----

function Find-JavaHome {
    $candidates = @(
        "C:\Program Files\Android\Android Studio\jbr",
        "C:\Program Files\Android\Android Studio Preview\jbr",
        (Join-Path $env:LOCALAPPDATA "Programs\Android Studio\jbr")
    )
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath (Join-Path $c "bin\java.exe"))) { return $c }
    }
    # 没装 Android Studio：沿用现有 JAVA_HOME，Gradle 自己会报版本不符
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        return $env:JAVA_HOME
    }
    return $null
}

function Find-Bash {
    $cmd = Get-Command bash -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { return $cmd.Source }
    foreach ($c in @("C:\Program Files\Git\bin\bash.exe", "C:\Program Files\Git\usr\bin\bash.exe")) {
        if (Test-Path -LiteralPath $c) { return $c }
    }
    return $null
}

function Find-Python {
    $cmd = Get-Command python -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { return $cmd.Source }
    $cmd = Get-Command py -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { return $cmd.Source }
    return $null
}

function Find-Adb {
    if ($env:ADB -and (Test-Path -LiteralPath $env:ADB -PathType Leaf)) { return $env:ADB }
    $cmd = Get-Command adb -ErrorAction SilentlyContinue
    if ($cmd -and $cmd.Source) { return $cmd.Source }
    $candidates = @(
        (Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"),
        (Join-Path $env:ANDROID_SDK_ROOT "platform-tools\adb.exe"),
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"),
        (Join-Path $env:USERPROFILE "Android\Sdk\platform-tools\adb.exe")
    )
    foreach ($c in $candidates) {
        if ($c -and (Test-Path -LiteralPath $c -PathType Leaf)) { return $c }
    }
    return $null
}

# ---- 3. 构建：Rust .so -> 插件资源 -> Gradle APK ----

if ($DoBuild) {
    $javaHome = Find-JavaHome
    if (-not $javaHome) { die "找不到 JDK：装个 Android Studio，或设置 JAVA_HOME 指向 JDK 17+" }
    $env:JAVA_HOME = $javaHome
    say "JDK: $javaHome"

    if ($DoPrebuild) {
        # Windows 沙箱里 vendored Lua 的 C 编译可能因系统临时目录不可写失败，
        # 统一指到工作区内已被 git 排除的目录。
        $localTmp = Join-Path $Root ".tmp-build\cargo-tmp"
        New-Item -ItemType Directory -Force -Path $localTmp | Out-Null
        $env:TMP = $localTmp
        $env:TEMP = $localTmp
        $env:MSYS_NO_PATHCONV = "1"

        # Git Bash 启动时会把 TMP 转成 /d/...，cargo 需要 Windows 风格路径，
        # 所以进 bash 后立刻用 cygpath -m 写回（与 install.sh 同口径）。
        # PS 5.1 传原生命令参数时会吃掉内嵌双引号，用 --% 停止解析、原样交给 bash。
        $bashExe = Find-Bash
        if (-not $bashExe) { die "找不到 Git Bash：装好 Git for Windows，或把 bash.exe 加入 PATH" }
        $androidLua = Join-Path $Root "android-lua"
        if (-not (Test-Path -LiteralPath (Join-Path $androidLua "build.sh"))) {
            die "缺少 android-lua/build.sh，构建链不完整"
        }
        say "编译 Lua 引擎（Rust + mlua，arm64-v8a / x86_64）…"
        Push-Location -LiteralPath $androidLua
        try {
            & $bashExe --% -c 'export TMP="$(cygpath -m "$TMP")" TEMP="$(cygpath -m "$TMP")"; bash build.sh'
            if ($LASTEXITCODE -ne 0) { die "Lua 引擎编译失败" }

            # release 还需要 Lua 5.4 字节码编译器
            if ($Release) {
                say "编译 luac54…"
                & cargo build --release --bin luac54 --offline
                if ($LASTEXITCODE -ne 0) { die "luac54 编译失败" }
            }
        } finally {
            Pop-Location
        }

        # 插件资源：debug 源码 / release 字节码
        $pythonExe = Find-Python
        if (-not $pythonExe) { die "找不到 python：装好 Python 3 并加入 PATH" }
        $buildPlugins = Join-Path $Root "tools\build_plugins.py"
        say "生成插件资源（$BuildType）…"
        & $pythonExe $buildPlugins $BuildType
        if ($LASTEXITCODE -ne 0) { die "插件资源生成失败" }
    } else {
        warn "跳过 Rust .so 与插件资源（-NoPrebuild）"
    }

    $gradleTask = if ($Release) { ":app:assembleRelease" } else { ":app:assembleDebug" }
    $gradlew = Join-Path $Root "gradlew.bat"
    if (-not (Test-Path -LiteralPath $gradlew)) { die "缺少 gradlew.bat" }
    $sw = [Diagnostics.Stopwatch]::StartNew()
    say "编译 $BuildType APK…"
    # gradlew.bat 不会自己 cd 到项目根，Gradle 直接把当前目录当工程根，
    # 所以必须在 $Root 下调用，否则会报「does not contain a Gradle build」。
    Push-Location -LiteralPath $Root
    try {
        & $gradlew $gradleTask --console=plain
        if ($LASTEXITCODE -ne 0) { die "编译失败（上面是 Gradle 的报错）" }
    } finally {
        Pop-Location
    }
    say ("编译完成，用时 {0}s" -f [int] $sw.Elapsed.TotalSeconds)
}

# ---- 4. APK 检查与仅构建模式 ----

$apkPath = Join-Path $Root $ApkRel
if (-not (Test-Path -LiteralPath $apkPath -PathType Leaf)) {
    die "找不到 $ApkRel：先跑一次不带 -NoBuild 的构建"
}
$apkSize = "{0:N1} MB" -f ((Get-Item -LiteralPath $apkPath).Length / 1MB)
say "APK: $ApkRel ($apkSize)"

if ($BuildOnly) {
    say "只构建模式，跳过安装。"
    exit 0
}

# ---- 5. adb 与设备选择 ----

$adb = Find-Adb
if (-not $adb) { die "找不到 adb：把 platform-tools 加进 PATH，或设置 ADB=<path\to\adb.exe>" }

& $adb start-server *> $null

function Get-OnlineDevices {
    $lines = & $adb devices 2>$null
    foreach ($line in $lines) {
        # 只认状态为 device 的（offline / unauthorized 都不算）
        if ($line -match '^(\S+)\s+device\s*$') { $Matches[1] }
    }
}

$online = @(Get-OnlineDevices)
if ($Serial) {
    if ($online -notcontains $Serial) {
        warn "设备 $Serial 现在不是 device 状态。当前在线："
        & $adb devices
        die "换一台，或者先在手机上确认「允许 USB 调试」"
    }
} else {
    switch ($online.Count) {
        0 {
            & $adb devices
            die "没有在线的设备：插好数据线 / 打开 USB 调试 / 或者 adb connect <ip>"
        }
        1 { $Serial = $online[0] }
        default {
            $physical = @($online | Where-Object { $_ -notlike 'emulator-*' })
            $emulators = @($online | Where-Object { $_ -like 'emulator-*' })
            # 真机优先：模拟器常年挂着，用户说「装到手机」就是想装真机。
            # 两台以上真机（或没有真机又有多个模拟器）还是让用户自己指定。
            if ($physical.Count -eq 1) {
                $Serial = $physical[0]
                say "跳过模拟器（$($emulators -join ', ')），自动选真机 $Serial"
            } elseif ($physical.Count -eq 0 -and $emulators.Count -eq 1) {
                $Serial = $emulators[0]
            } else {
                $online | ForEach-Object { "    $_" } | Write-Host
                die "有 $($online.Count) 台设备同时在线，用 -s <设备号> 指定一台"
            }
        }
    }
}

$model = ((& $adb -s $Serial shell getprop ro.product.model 2>$null) -join '').Trim()
if ($model) { say "目标设备: $Serial ($model)" } else { say "目标设备: $Serial" }

# ---- 6. 安装 / 拉起 / 日志 ----

if ($Log) { & $adb -s $Serial logcat -c *> $null }

say "安装中…"
# -r 覆盖安装；-d 允许降级（本地反复出包时版本号可能没涨）
$installOut = (& $adb -s $Serial install -r -d $apkPath 2>&1 | Out-String)
if ($installOut -match 'Success') {
    say "安装成功"
} else {
    [Console]::Error.WriteLine($installOut.Trim())
    die "安装失败（若提示签名不一致，先卸载旧包再装）"
}

if ($DoLaunch) {
    say "拉起 App…"
    & $adb -s $Serial shell am start -n $Launcher *> $null
    if ($LASTEXITCODE -ne 0) { warn "自动拉起失败，手动点开吧" }
}

if ($Log) {
    say "跟随日志（Ctrl-C 退出）…"
    $appPid = ""
    for ($n = 0; $n -lt 5; $n++) {
        # 不能用 $pid：那是 PowerShell 的只读自动变量
        $appPid = ((& $adb -s $Serial shell pidof -s $Pkg 2>$null) -join '').Trim()
        if ($appPid) { break }
        Start-Sleep -Milliseconds 400
    }
    if ($appPid) {
        & $adb -s $Serial logcat -v time "--pid=$appPid"
    } else {
        warn "拿不到进程号，退化为按包名过滤"
        & $adb -s $Serial logcat -v time | Where-Object { $_ -match [regex]::Escape($Pkg) }
    }
}

say "全部完成。"
