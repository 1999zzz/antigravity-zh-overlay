$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$MarkerStart = "<!-- zh-cn-output-standard:start -->"
$MarkerEnd = "<!-- zh-cn-output-standard:end -->"

$GeminiDir = Join-Path $env:USERPROFILE ".gemini"
$RulesDir = Join-Path $GeminiDir "config\rules"
$TargetGemini = Join-Path $GeminiDir "GEMINI.md"
$TargetRule = Join-Path $RulesDir "zh-cn-output.md"
$SourceGemini = Join-Path $ScriptDir "GEMINI.md"
$SourceRule = Join-Path $ScriptDir "zh-cn-output.md"

New-Item -ItemType Directory -Force -Path $GeminiDir | Out-Null
New-Item -ItemType Directory -Force -Path $RulesDir | Out-Null

# 同步模块化规则文件（独立文件，幂等覆盖）
Copy-Item -Path $SourceRule -Destination $TargetRule -Force

$SourceContent = Get-Content -Path $SourceGemini -Raw -Encoding UTF8

if (-not (Test-Path $TargetGemini)) {
    Set-Content -Path $TargetGemini -Value $SourceContent -Encoding UTF8
    Write-Host "已创建全局规则: $TargetGemini"
} else {
    $TargetContent = Get-Content -Path $TargetGemini -Raw -Encoding UTF8
    $StartIdx = $TargetContent.IndexOf($MarkerStart)
    $EndIdx = $TargetContent.IndexOf($MarkerEnd)
    if ($StartIdx -ge 0 -and $EndIdx -gt $StartIdx) {
        $SrcStart = $SourceContent.IndexOf($MarkerStart)
        $SrcEnd = $SourceContent.IndexOf($MarkerEnd)
        $Block = $SourceContent.Substring($SrcStart, $SrcEnd + $MarkerEnd.Length - $SrcStart)
        $Updated = $TargetContent.Substring(0, $StartIdx) + $Block + $TargetContent.Substring($EndIdx + $MarkerEnd.Length)
        Set-Content -Path $TargetGemini -Value $Updated -Encoding UTF8
        Write-Host "已更新全局规则区块: $TargetGemini"
    } else {
        Add-Content -Path $TargetGemini -Value "`r`n$SourceContent" -Encoding UTF8
        Write-Host "已追加中文输出规则至: $TargetGemini"
    }
}

Write-Host "已同步模块化规则: $TargetRule"
Write-Host "完成！新发起的桌面端或手机 Remote Control 会话将自动加载简体中文规则。"
