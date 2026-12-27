# How the turn that took one message ended, from Codex's own saved session. Reads only.
param([string]$ThreadId, [string]$Message)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)

function Field($row, [string]$name) {
    if ($null -eq $row) { return $null }
    $property = $row.PSObject.Properties[$name]
    if ($null -ne $property) { return $property.Value }
    return $null
}
function Squash([string]$text) { return ($text -replace '\s+', ' ').Trim() }

try {
    if ($ThreadId -notmatch '^[A-Za-z0-9-]{1,80}$') { throw 'Unexpected thread id' }
    $wanted = Squash ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($Message)))
    if (-not $wanted) { throw 'No message to look for' }
    $codex = if ($env:CODEX_HOME) { $env:CODEX_HOME } else { Join-Path $env:USERPROFILE '.codex' }

    $held = $false
    $lock = Join-Path $codex "thread-writer-locks\$ThreadId.lock"
    if (Test-Path -LiteralPath $lock) {
        try { ([IO.File]::Open($lock, 'Open', 'Read', 'None')).Close() } catch { $held = $true }
    }

    $file = $null
    foreach ($name in 'sessions', 'archived_sessions') {
        $folder = Join-Path $codex $name
        if (-not $file -and (Test-Path -LiteralPath $folder)) {
            $file = Get-ChildItem -LiteralPath $folder -Recurse -File -Filter "*$ThreadId.jsonl" |
                Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1
        }
    }
    $turn = $null; $current = $null
    if ($file) {
        $stream = [IO.File]::Open($file.FullName, 'Open', 'Read', 'ReadWrite, Delete')
        $reader = New-Object IO.StreamReader($stream, (New-Object Text.UTF8Encoding($false)))
        try {
            $limit = 33554432L
            if ($stream.Length -gt $limit) { [void]$stream.Seek(-$limit, 'End'); [void]$reader.ReadLine() }
            while ($null -ne ($line = $reader.ReadLine())) {
                if ($line -notmatch '"type":"(?:task_started|turn_started|task_complete|turn_complete|turn_aborted)"|"role":"user"') { continue }
                # The last line may still be being written.
                try { $payload = Field ($line | ConvertFrom-Json) 'payload' } catch { continue }
                $type = Field $payload 'type'
                $id = Field $payload 'turn_id'
                if ($type -in 'task_started', 'turn_started') {
                    $current = @{ id = $id; state = 'open'; result = ''; error = '' }
                } elseif ($type -eq 'message' -and (Field $payload 'role') -eq 'user' -and $current -and $current.state -eq 'open') {
                    $text = @(Field $payload 'content' | ForEach-Object { Field $_ 'text' }) -join ' '
                    if ((Squash $text).Contains($wanted)) { $turn = $current }
                } elseif ($type -in 'task_complete', 'turn_complete' -and $current -and $current.id -eq $id) {
                    $failure = Field $payload 'error'
                    $current.state = if ($failure) { 'failed' } else { 'finished' }
                    $current.error = [string](Field $failure 'message')
                    $current.result = [string](Field $payload 'last_agent_message')
                } elseif ($type -eq 'turn_aborted' -and $current -and (-not $id -or $current.id -eq $id)) {
                    $current.state = 'stopped'
                }
            }
        } finally { $reader.Dispose() }
    }
    $answer = [ordered]@{ held = $held; found = [bool]$file; turn = $null; result = ''; error = '' }
    if ($turn) {
        $answer.turn = $turn.state
        $answer.result = $turn.result.Substring(0, [Math]::Min($turn.result.Length, 200000))
        $answer.error = $turn.error.Substring(0, [Math]::Min($turn.error.Length, 500))
    }
} catch { $answer = @{ failure = $_.Exception.Message } }
'HEYMIKE ' + (ConvertTo-Json -InputObject $answer -Compress)
