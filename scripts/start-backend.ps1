# 后端开发环境启动脚本
#
# 用法：
#   1. 复制项目根目录的 .env.example 为 .env 并填入真实值
#   2. PowerShell 中执行：.\scripts\start-backend.ps1
#
# 也可以直接指定参数覆盖：.\scripts\start-backend.ps1 -Profile test

param(
    [string]$Profile = "",
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"

$backendDir = Split-Path -Parent $PSScriptRoot
$projectRoot = Split-Path -Parent $backendDir

# ---------- 1. 加载 .env ----------
$envFile = Join-Path $projectRoot ".env"

if (Test-Path $envFile) {
    Write-Host "读取环境变量：$envFile" -ForegroundColor Cyan

    Get-Content $envFile | ForEach-Object {
        $line = $_.Trim()

        # 跳过空行与注释
        if ($line -eq "" -or $line.StartsWith("#")) {
            return
        }

        $parts = $line.Split("=", 2)

        if ($parts.Length -ne 2) {
            return
        }

        $key = $parts[0].Trim()
        $value = $parts[1].Trim().Trim('"').Trim("'")

        [Environment]::SetEnvironmentVariable($key, $value, "Process")
    }
} else {
    Write-Host "未找到 $envFile，将直接使用当前进程的环境变量。" -ForegroundColor Yellow
}

# ---------- 2. 校验必填项 ----------
$jwtSecret = $env:JWT_SECRET

if ([string]::IsNullOrWhiteSpace($jwtSecret)) {
    Write-Host "缺少 JWT_SECRET：请先在 .env 中配置至少 32 字节的随机串。" -ForegroundColor Red
    Write-Host "生成方式：openssl rand -base64 48" -ForegroundColor Yellow
    exit 1
}

if ($jwtSecret.Length -lt 32) {
    Write-Host "JWT_SECRET 过短（当前 $($jwtSecret.Length) 字符，至少需要 32）。" -ForegroundColor Red
    exit 1
}

if ([string]::IsNullOrWhiteSpace($env:DB_PASSWORD)) {
    Write-Host "提示：DB_PASSWORD 为空，如果数据库账号有密码请检查 .env。" -ForegroundColor Yellow
}

if ([string]::IsNullOrWhiteSpace($env:DEEPSEEK_API_KEY)) {
    Write-Host "提示：未配置 DEEPSEEK_API_KEY，AI 助手将运行在离线规则模式。" -ForegroundColor Yellow
}

# ---------- 3. 启动 ----------
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
    $env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.2"
}

if ([string]::IsNullOrWhiteSpace($env:MAVEN_OPTS)) {
    $env:MAVEN_OPTS = "-Dfile.encoding=UTF-8"
}

Write-Host "JAVA_HOME = $env:JAVA_HOME" -ForegroundColor Cyan

$mvn = "D:\develop\apache-maven-3.9.16\bin\mvn.cmd"

if (-not (Test-Path $mvn)) {
    $mvn = "mvn"
}

Set-Location $backendDir

$goals = @("spring-boot:run")

if (-not [string]::IsNullOrWhiteSpace($Profile)) {
    $goals += "-Dspring-boot.run.profiles=$Profile"
}

if ($SkipTests) {
    Write-Host "已跳过测试。" -ForegroundColor Cyan
}

& $mvn $goals
