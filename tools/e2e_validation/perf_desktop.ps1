<# Start time, idle CPU and memory of a packaged Mike.exe. Each start has its own fresh root under
   desktop-app\build\qa, never Mike's real folder, and only processes started here are ended.
   pwsh tools/e2e_validation/perf_desktop.ps1 -Exe <Mike.exe> -Root <...\build\qa\perf> [-Samples 20] #>
param([Parameter(Mandatory)][string]$Exe, [Parameter(Mandatory)][string]$Root, [int]$Samples = 20, [int]$IdleSeconds = 15)
$ErrorActionPreference = 'Stop'
$Root = [IO.Path]::GetFullPath($Root)
if ($Root -notmatch '\\desktop-app\\build\\qa\\') { throw 'The root must be under desktop-app\build\qa' }
function Get-Family([int]$Id) {
    $all = Get-CimInstance Win32_Process -Property ProcessId, ParentProcessId, CreationDate
    $born = ($all | Where-Object ProcessId -eq $Id).CreationDate
    $found = @($Id); $next = @($Id)
    while ($next) { $next = @($all | Where-Object { $_.ParentProcessId -in $next -and $_.CreationDate -ge $born -and $_.ProcessId -notin $found } | ForEach-Object { [int]$_.ProcessId }); $found += $next }
    Get-Process -Id $found -ErrorAction SilentlyContinue
}
function Get-Point($Values, $Part) { $s = @($Values | Sort-Object); $s[[Math]::Max(0, [Math]::Ceiling($Part * $s.Count) - 1)] }
$starts = @(); $idle = $null
foreach ($i in 1..$Samples) {
    $folder = Join-Path $Root "run-$PID-$i"
    $watch = [Diagnostics.Stopwatch]::StartNew()
    $p = Start-Process $Exe -ArgumentList '--root', "`"$folder`"" -PassThru
    try {
        while ($true) {
            if ($watch.Elapsed.TotalSeconds -gt 40) { throw "start $i showed no window in 40 s" }
            $family = @(Get-Process -Id $p.Id -ErrorAction SilentlyContinue)
            if (-not ($family | Where-Object MainWindowHandle -ne 0)) { $family = @(Get-Process -Name $p.ProcessName -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $Exe -and $_.StartTime -ge $p.StartTime }) }
            if ($family | Where-Object MainWindowHandle -ne 0) { break }
            Start-Sleep -Milliseconds 25
        }
        $starts += [int]$watch.ElapsedMilliseconds
        if ($i -eq $Samples) {
            Start-Sleep 10
            $before = Get-Family $p.Id; $cpu = ($before | Measure-Object CPU -Sum).Sum; $t = [Diagnostics.Stopwatch]::StartNew()
            Start-Sleep $IdleSeconds
            $after = Get-Family $p.Id
            $idle = [ordered]@{
                seconds = $IdleSeconds; processes = @($after).Count
                cpuPercentOfOneCore = [Math]::Round(100 * (($after | Measure-Object CPU -Sum).Sum - $cpu) / $t.Elapsed.TotalSeconds, 1)
                privateMb = [Math]::Round(($after | Measure-Object PrivateMemorySize64 -Sum).Sum / 1MB)
                workingSetMb = [Math]::Round(($after | Measure-Object WorkingSet64 -Sum).Sum / 1MB)
            }
        }
    } finally { Get-Family $p.Id | Stop-Process -Force -Confirm:$false -ErrorAction SilentlyContinue; Start-Sleep -Milliseconds 500 }
}
$result = [ordered]@{ exe = $Exe; samples = $starts.Count; windowP50Ms = Get-Point $starts .5; windowP95Ms = Get-Point $starts .95; windowMaxMs = ($starts | Measure-Object -Maximum).Maximum; values = $starts; idle = $idle; limits = 'Process start to a window handle on a fresh, empty root; not to a loaded chat list.' }
$result | ConvertTo-Json -Depth 4 | Tee-Object (Join-Path $Root 'desktop.json')
