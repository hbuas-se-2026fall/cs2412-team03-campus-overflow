<#
.SYNOPSIS
  从 git 历史生成逐日提交序列，用于燃尽图取数复算。

.DESCRIPTION
  仓库内没有独立的燃尽 CSV，五份 Sprint 文档里的燃尽表是早期按
  GitHub Issue closed_at 统计的。本脚本提供**另一条可复算的通道**：
  直接按作者日期统计每日合并到 origin/develop 的提交数，
  用于核对 Sprint 文档里的燃尽表活跃度是否与仓库事实吻合。

  注意口径差异：本脚本统计的是「提交数」，Sprint 文档燃尽表统计的是
  「Issue 关闭数」。两者不能互相替代，只用于交叉验证进度节奏。

.EXAMPLE
  pwsh -File generate-burndown.ps1
  pwsh -File generate-burndown.ps1 -Branch origin/develop -OutFile burndown-commits.csv
#>
param(
    [string]$Branch  = "origin/develop",
    [string]$OutFile = "burndown-commits.csv",
    [string]$From    = "",
    [string]$To      = ""
)

$ErrorActionPreference = "Stop"

# 定位仓库根目录（向上查找 .git），允许从任意子目录运行
$root = $PSScriptRoot
while ($root -and -not (Test-Path (Join-Path $root ".git"))) {
    $parent = Split-Path $root -Parent
    if ($parent -eq $root) { $root = $null; break }
    $root = $parent
}
if (-not $root) { Write-Error "未找到 .git，无法定位仓库根目录。" }
Push-Location $root

# 取全部非合并提交的作者日期
$logArgs = @("log", "--no-merges", "--date=short", "--pretty=format:%ad", $Branch)
if ($From) { $logArgs += "--since=$From" }
if ($To)   { $logArgs += "--until=$To" }

$dates = & git @logArgs
if ($LASTEXITCODE -ne 0) { Write-Error "git log 失败。分支 $Branch 是否存在？" }

# 按日聚合
$counts = @{}
foreach ($d in $dates) {
    if ([string]::IsNullOrWhiteSpace($d)) { continue }
    if ($counts.ContainsKey($d)) { $counts[$d]++ } else { $counts[$d] = 1 }
}

if ($counts.Count -eq 0) { Write-Error "没有取到任何提交。" }

# 生成连续日期序列（含空档日，空档记 0 —— 这正是燃尽图要看的东西）
$sorted = $counts.Keys | Sort-Object
$start  = [datetime]::ParseExact($sorted[0],       "yyyy-MM-dd", $null)
$end    = [datetime]::ParseExact($sorted[-1],      "yyyy-MM-dd", $null)

$rows = @()
$total = 0
$cur = $start
while ($cur -le $end) {
    $key = $cur.ToString("yyyy-MM-dd")
    $n = if ($counts.ContainsKey($key)) { $counts[$key] } else { 0 }
    $total += $n
    $rows += [pscustomobject]@{
        date        = $key
        commits     = $n
        cumulative  = $total
    }
    $cur = $cur.AddDays(1)
}

$rows | Export-Csv -Path $OutFile -NoTypeInformation -Encoding UTF8

Write-Host ""
Write-Host "分支        : $Branch"
Write-Host "日期范围    : $($start.ToString('yyyy-MM-dd')) ~ $($end.ToString('yyyy-MM-dd'))"
Write-Host "非合并提交  : $total"
Write-Host "有提交的天数: $($sorted.Count) / $($rows.Count)"
Write-Host "输出文件    : $OutFile"
Write-Host ""

# 标出空档段（连续 0 提交的日子）
$gaps = @()
$runStart = $null
foreach ($r in $rows) {
    if ($r.commits -eq 0) {
        if ($null -eq $runStart) { $runStart = $r.date }
    } else {
        if ($null -ne $runStart) {
            $gaps += "$runStart ~ $(([datetime]$r.date).AddDays(-1).ToString('yyyy-MM-dd'))"
            $runStart = $null
        }
    }
}
if ($null -ne $runStart) {
    $gaps += "$runStart ~ $($end.ToString('yyyy-MM-dd'))"
}

if ($gaps.Count -gt 0) {
    Write-Host "空档段（连续无提交）："
    $gaps | ForEach-Object { Write-Host "  - $_" }
} else {
    Write-Host "无空档段。"
}

Pop-Location
