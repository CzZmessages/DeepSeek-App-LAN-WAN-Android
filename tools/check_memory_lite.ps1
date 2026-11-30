# check_memory_lite.ps1 - lightweight consistency checker for the Memory tree.
# ASCII-only source; root derived from the script location; no absolute paths.
# Checks:
#   A. relative .md links resolve
#   B. section numbers are unique within a file
#   C. TOC start lines match the real heading lines (repairable with -Fix)
# Usage: pwsh -File tools/check_memory_lite.ps1 [-Fix]

[CmdletBinding()]
param(
    [switch]$Fix
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$mem = Join-Path $root 'Memory'

if (-not (Test-Path -LiteralPath $mem -PathType Container)) {
    Write-Output "FAIL: Memory directory not found: Memory"
    exit 1
}

$files = @(Get-ChildItem -LiteralPath $mem -Recurse -File -Filter '*.md' | Sort-Object FullName)
if ($files.Count -eq 0) {
    Write-Output "FAIL: no .md files under Memory"
    exit 1
}

$problems = New-Object System.Collections.Generic.List[string]

function Get-RelPath([string]$full) {
    $r = $root.TrimEnd('\', '/')
    if ($full.StartsWith($r, [System.StringComparison]::OrdinalIgnoreCase)) {
        return $full.Substring($r.Length).TrimStart('\', '/').Replace('\', '/')
    }
    return $full
}

function Add-Problem([string]$text) {
    $problems.Add($text) | Out-Null
}

# ---------------- Check A: relative .md links resolve ----------------
foreach ($f in $files) {
    $lines = [System.IO.File]::ReadAllLines($f.FullName)
    $relFile = Get-RelPath $f.FullName
    for ($i = 0; $i -lt $lines.Count; $i++) {
        foreach ($m in [regex]::Matches($lines[$i], '\[[^\]]*\]\(([^)]+)\)')) {
            $target = $m.Groups[1].Value.Trim()
            if ($target -match '^<(.+)>$') { $target = $Matches[1].Trim() }
            $target = ($target -split '\s+"')[0].Trim()
            $target = ($target -split '#')[0]
            $target = ($target -split '\?')[0]
            if ([string]::IsNullOrWhiteSpace($target)) { continue }
            if ($target -match '^[a-zA-Z][a-zA-Z0-9+.-]*:') { continue }
            if ($target.StartsWith('/') -or $target.StartsWith('\')) { continue }
            if ($target -notmatch '(?i)\.md$') { continue }
            $candidate = Join-Path (Split-Path -Parent $f.FullName) $target
            if (-not (Test-Path -LiteralPath $candidate)) {
                Add-Problem ("LINK-BROKEN {0}:{1} -> {2}" -f $relFile, ($i + 1), $target)
            }
        }
    }
}

# ---------------- Check B + C: sections and TOC ----------------
foreach ($f in $files) {
    $lines = [System.IO.File]::ReadAllLines($f.FullName)
    $relFile = Get-RelPath $f.FullName
    $sectionLine = @{}
    $dupLine = @{}

    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match '^\s{0,3}##(?!#)\s+(\d+(?:\.\d+)*)\.?(?:\s|$)') {
            $num = $Matches[1]
            if ($sectionLine.ContainsKey($num)) {
                if (-not $dupLine.ContainsKey($num)) { $dupLine[$num] = ($i + 1) }
            } else {
                $sectionLine[$num] = ($i + 1)
            }
        }
    }

    foreach ($num in $dupLine.Keys) {
        Add-Problem ("DUP-SECTION {0}:{1} -> {2}" -f $relFile, $dupLine[$num], $num)
    }

    $changed = $false
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -notmatch '^\s*\|\s*\u00A7\s*(\d+(?:\.\d+)*)\s*\|') { continue }
        $num = $Matches[1]
        $cells = $lines[$i].Split('|')
        if ($cells.Count -lt 5) { continue }
        $declaredText = $cells[3].Trim()
        if ($declaredText -notmatch '^\d+$') {
            Add-Problem ("TOC-DRIFT {0}:{1} -> sec={2} declared={3} actual=missing-or-nonnumeric" -f $relFile, ($i + 1), $num, $declaredText)
            continue
        }
        $declared = [int]$declaredText
        if (-not $sectionLine.ContainsKey($num)) {
            Add-Problem ("TOC-DRIFT {0}:{1} -> sec={2} declared={3} actual=missing" -f $relFile, ($i + 1), $num, $declared)
            continue
        }
        $actual = [int]$sectionLine[$num]
        if ($declared -ne $actual) {
            if ($Fix) {
                $cells[3] = " $actual "
                $lines[$i] = ($cells -join '|')
                $changed = $true
            } else {
                Add-Problem ("TOC-DRIFT {0}:{1} -> sec={2} declared={3} actual={4}" -f $relFile, ($i + 1), $num, $declared, $actual)
            }
        }
    }

    if ($changed) {
        $text = ($lines -join "`n")
        if (-not $text.EndsWith("`n")) { $text += "`n" }
        [System.IO.File]::WriteAllText($f.FullName, $text, (New-Object System.Text.UTF8Encoding($false)))
        Write-Output ("FIXED: {0}" -f $relFile)
    }
}

Write-Output ("files checked: {0}" -f $files.Count)
if ($problems.Count -eq 0) {
    Write-Output "OK"
    exit 0
}
$problems | Sort-Object -Unique | ForEach-Object { Write-Output ("  " + $_) }
Write-Output ("PROBLEMS: {0}" -f $problems.Count)
exit 1
