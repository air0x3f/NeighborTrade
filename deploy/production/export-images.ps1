<#
.SYNOPSIS
    在开发机（Docker Desktop、Linux 容器模式）导出生产镜像，供无法访问 Docker Hub 的服务器离线导入。

.DESCRIPTION
    构建 backend / frontend / mysql 三个本地镜像，拉取 caddy，合并保存为单个 tar。
    生成的 tar 用 scp/rsync 上传到服务器，执行 docker load，再用 deploy.sh --prebuilt 启动。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File deploy\production\export-images.ps1

.EXAMPLE
    # 服务器是 ARM（如部分云厂商的 ARM 规格）时，必须按目标架构重建
    powershell -ExecutionPolicy Bypass -File deploy\production\export-images.ps1 -Platform linux/arm64
#>
[CmdletBinding()]
param(
    [string]$OutputDirectory = "work\offline-images",
    [string]$ArchiveName = "neighbortrade-images.tar",
    [string]$Platform = "linux/amd64"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
$ProjectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
Set-Location $ProjectRoot

function Invoke-Native {
    param([string]$Description, [string[]]$Arguments)
    Write-Host "==> $Description" -ForegroundColor Cyan
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "命令失败（exit $LASTEXITCODE）：docker $($Arguments -join ' ')"
    }
}

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "未找到 docker。请先安装并启动 Docker Desktop（Linux 容器模式）。"
}
& docker info *> $null
if ($LASTEXITCODE -ne 0) {
    throw "Docker 守护进程未运行。请启动 Docker Desktop 后重试。"
}

$env:DOCKER_DEFAULT_PLATFORM = $Platform
$Images = @(
    "neighbortrade-backend:local",
    "neighbortrade-frontend:local",
    "neighbortrade-mysql:8.4.13"
)

Invoke-Native "构建应用镜像（首次可能需要 5-20 分钟）" @("compose", "build", "backend", "frontend")

foreach ($image in $Images) {
    & docker image inspect $image *> $null
    if ($LASTEXITCODE -ne 0) {
        throw "缺少镜像 $image。数据库镜像请先在有网络的环境执行一次 docker compose build db，再重试本脚本。"
    }
}

# 入口镜像允许失败：本机若被网络限制拉不到 Docker Hub，服务器通常可以自行 pull。
Write-Host "==> 尝试拉取 Caddy 入口镜像" -ForegroundColor Cyan
& docker pull caddy:2-alpine *> $null
if ($LASTEXITCODE -eq 0) {
    $Images += "caddy:2-alpine"
} else {
    Write-Warning "拉取 caddy:2-alpine 失败；离线包不含入口镜像，服务器上需执行 docker pull caddy:2-alpine"
}

$OutputPath = Join-Path $ProjectRoot $OutputDirectory
New-Item -ItemType Directory -Force -Path $OutputPath | Out-Null
$ArchivePath = Join-Path $OutputPath $ArchiveName
if (Test-Path $ArchivePath) { Remove-Item $ArchivePath -Force }

Write-Host "==> 保存镜像到 $ArchivePath（约 1.5 GB）" -ForegroundColor Cyan
& docker save -o $ArchivePath @Images
if ($LASTEXITCODE -ne 0) { throw "docker save 失败（exit $LASTEXITCODE）" }

$Hash = (Get-FileHash -Algorithm SHA256 -Path $ArchivePath).Hash.ToLowerInvariant()
$SizeGb = [math]::Round((Get-Item $ArchivePath).Length / 1GB, 2)
Set-Content -Path "$ArchivePath.sha256" -Value "$Hash  $ArchiveName" -Encoding ascii

Write-Host ""
Write-Host "离线镜像包已生成：$ArchivePath（$SizeGb GB，$Platform）" -ForegroundColor Green
Write-Host "SHA256：$Hash"
Write-Host ""
Write-Host "接下来在服务器上执行（不要上传 .secrets）："
Write-Host "  scp $ArchiveName $ArchiveName.sha256 <用户>@<服务器>:/opt/neighbortrade/work/"
Write-Host "  cd /opt/neighbortrade && sha256sum -c work/$ArchiveName.sha256"
Write-Host "  docker load -i work/$ArchiveName"
Write-Host "  bash deploy/production/deploy.sh --prebuilt"
Write-Host ""
Write-Host "提示：服务器架构必须与 $Platform 一致；ARM 服务器请用 -Platform linux/arm64 重新导出。"