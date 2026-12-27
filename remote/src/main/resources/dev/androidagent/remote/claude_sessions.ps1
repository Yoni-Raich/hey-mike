param([ValidateSet('list','read','busy')][string]$Mode, [string]$SessionId, [string]$ClientId)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$uuidPattern = '^[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$'
$configPath = if ($env:CLAUDE_CONFIG_DIR) { $env:CLAUDE_CONFIG_DIR } else { Join-Path $env:USERPROFILE '.claude' }
$projectsPath = Join-Path $configPath 'projects'

function Field($row, [string]$name) {
    if ($null -eq $row) { return $null }
    $property = $row.PSObject.Properties[$name]
    if ($null -ne $property) { return $property.Value }
    return $null
}
# A user record Claude Code wrote itself, such as a background task's
# notification. Records of older versions carry no origin and are the user's.
function IsAutomatic($row) {
    $kind = Field (Field $row 'origin') 'kind'
    return $null -ne $kind -and $kind -ne 'human'
}
function IsLink($file) { return ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0 }
function ContentText($content) {
    if ($content -is [string]) { return $content }
    $parts = @($content | Where-Object { (Field $_ 'type') -eq 'text' -and (Field $_ 'text') -is [string] } | ForEach-Object { Field $_ 'text' })
    return $parts -join "`n"
}
function Stamp($value) {
    try { return [DateTimeOffset]::Parse([string]$value).ToUnixTimeMilliseconds() } catch { return 0L }
}
function TranscriptFiles {
    if ((Test-Path -LiteralPath $configPath) -and (IsLink (Get-Item -LiteralPath $configPath))) { throw 'Claude configuration directory is a symlink' }
    if (-not (Test-Path -LiteralPath $projectsPath)) { return @() }
    if (IsLink (Get-Item -LiteralPath $projectsPath)) { throw 'Claude projects directory is a symlink' }
    $found = New-Object 'System.Collections.Generic.List[object]'
    foreach ($folder in Get-ChildItem -LiteralPath $projectsPath -Directory) {
        if (IsLink $folder) { continue }
        foreach ($file in Get-ChildItem -LiteralPath $folder.FullName -File -Filter '*.jsonl') {
            if ($file.BaseName -match $uuidPattern -and -not (IsLink $file)) { [void]$found.Add($file) }
            if ($found.Count -gt 10000) { throw 'Too many Claude transcripts; narrow the project inventory' }
        }
    }
    return @($found | Sort-Object LastWriteTimeUtc -Descending)
}
function Holders {
    if ($ClientId -and $ClientId -notmatch $uuidPattern) { throw 'Invalid Claude client ID' }
    # Per session ID: 'other' when another Claude client holds it, 'mike' when
    # only CLIs that Mike launched do. Mike's launch files live in .hey-mike\claude
    # and, for relayed chats, in .hey-mike\codex-relay.
    $ids = @{}
    $mikePids = @{}
    $processes = @(Get-CimInstance Win32_Process -ErrorAction Stop)
    foreach ($process in $processes) {
        if ($process.Name -notmatch 'claude|node') { continue }
        $command = [string]$process.CommandLine
        if ($command -notmatch '(?i)claude') { continue }
        $mike = $command -match '[\\/]\.hey-mike[\\/](?:claude|codex-relay)[\\/]'
        $kind = if ($mike) { 'mike' } else { 'other' }
        $client = [regex]::Match($command, '[\\/]\.hey-mike[\\/]codex-relay[\\/]([0-9a-fA-F-]{36})[\\/][0-9a-fA-F]{64}[\\/]')
        if ($ClientId -and $client.Success -and $client.Groups[1].Value -match $uuidPattern) {
            $kind = if ($client.Groups[1].Value -eq $ClientId) { 'mine' } else { 'other' }
        }
        if ($mike) { $mikePids[[int]$process.ProcessId] = $kind }
        foreach ($match in [regex]::Matches($command, '(?:--resume|--session-id|-r)(?:\s+|=)["'']?([0-9a-fA-F-]{36})(?:["''\s]|$)')) {
            $sid = $match.Groups[1].Value
            if ($sid -notmatch $uuidPattern) { continue }
            if ($kind -eq 'other' -or -not $ids.ContainsKey($sid) -or $ids[$sid] -eq 'mine') { $ids[$sid] = $kind }
        }
    }
    $sessionsPath = Join-Path $configPath 'sessions'
    if (Test-Path -LiteralPath $sessionsPath) {
        if (-not (IsLink (Get-Item -LiteralPath $sessionsPath))) {
            foreach ($file in Get-ChildItem -LiteralPath $sessionsPath -File -Filter '*.json') {
                if ((IsLink $file) -or $file.Length -gt 65536) { continue }
                try {
                    $row = [IO.File]::ReadAllText($file.FullName) | ConvertFrom-Json
                    $ownerPid = Field $row 'pid'
                    if (-not $ownerPid) { $ownerPid = $file.BaseName }
                    $sid = Field $row 'sessionId'
                    if (-not $sid) { $sid = Field $row 'session_id' }
                    if ($sid -match $uuidPattern -and @($processes | Where-Object { $_.ProcessId -eq [int]$ownerPid }).Count -gt 0) {
                        $kind = if ($mikePids.ContainsKey([int]$ownerPid)) { $mikePids[[int]$ownerPid] } else { 'other' }
                        if ($kind -eq 'other' -or -not $ids.ContainsKey($sid) -or $ids[$sid] -eq 'mine') { $ids[$sid] = $kind }
                    }
                } catch { }
            }
        }
    }
    return $ids
}
function SliceLines($file) {
    $stream = [IO.File]::Open($file.FullName, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
    try {
        $length = [Math]::Min(524288L, $stream.Length)
        $bytes = New-Object byte[] ([int]$length)
        [void]$stream.Read($bytes, 0, $bytes.Length)
        $head = [Text.Encoding]::UTF8.GetString($bytes)
        if ($stream.Length -gt 524288) {
            [void]$stream.Seek([Math]::Max(524288L, $stream.Length - 524288L), [IO.SeekOrigin]::Begin)
            $tailBytes = New-Object byte[] ([int]($stream.Length - $stream.Position))
            [void]$stream.Read($tailBytes, 0, $tailBytes.Length)
            $tail = [Text.Encoding]::UTF8.GetString($tailBytes)
            $head = $head.Substring(0, [Math]::Max(0, $head.LastIndexOf("`n")))
            $break = $tail.IndexOf("`n")
            $tail = if ($break -ge 0) { $tail.Substring($break + 1) } else { '' }
            $head += "`n" + $tail
        }
        return $head.Split("`n")
    } finally { $stream.Dispose() }
}
function Metadata($file, $holders) {
    $cwd = ''; $custom = ''; $title = ''; $summary = ''; $first = ''; $model = ''
    foreach ($line in SliceLines $file) {
        # Parsing every record of every transcript took most of a listing. Only
        # the first folder, the titles and the first prompt need a parsed row.
        $wanted = (-not $cwd) -or ($line -match '"type"\s*:\s*"(?:custom-title|ai-title|summary)"') -or ((-not $first) -and $line -match '"type"\s*:\s*"user"')
        if (-not $wanted) {
            if ($line -match '"type"\s*:\s*"assistant"' -and $line -notmatch '"isSidechain"\s*:\s*true' -and $line -notmatch '"teamName"\s*:\s*"' -and $line -match '"model"\s*:\s*"([^"\\]+)"') { $model = $Matches[1] }
            continue
        }
        try { $row = ConvertFrom-Json -InputObject $line } catch { continue }
        if ($null -eq $row -or (Field $row 'isSidechain') -or (Field $row 'teamName')) { continue }
        # The folder the session started in names its project. A later cd or
        # worktree must not move it: `claude --resume` only finds it from there.
        if (-not $cwd -and (Field $row 'cwd')) { $cwd = [string](Field $row 'cwd') }
        switch (Field $row 'type') {
            'custom-title' { if (Field $row 'customTitle') { $custom = [string](Field $row 'customTitle') } }
            'ai-title' { if (Field $row 'aiTitle') { $title = [string](Field $row 'aiTitle') } }
            'summary' { if (Field $row 'summary') { $summary = [string](Field $row 'summary') } }
            'user' { if (-not $first -and -not (Field $row 'isMeta') -and -not (Field $row 'isCompactSummary') -and -not (IsAutomatic $row)) { $first = ContentText (Field (Field $row 'message') 'content'); if ($first.Length -gt 140) { $first = $first.Substring(0,140) } } }
            'assistant' { if (Field (Field $row 'message') 'model') { $model = [string](Field (Field $row 'message') 'model') } }
        }
    }
    if ($cwd -notmatch '^(?:[A-Za-z]:[\\/]|/|\\\\)') { return $null }
    $name = if ($custom) { $custom } elseif ($title) { $title } else { $summary }
    $label = if ($name) { $name } elseif ($first) { $first } else { 'Claude conversation' }
    if ($label.Length -gt 200) { $label = $label.Substring(0,200) }
    if ($name.Length -gt 200) { $name = $name.Substring(0,200) }
    return [ordered]@{id=$file.BaseName;cwd=$cwd;title=$label;name=$(if ($name) {$name} else {$null});updatedAt=([DateTimeOffset]$file.LastWriteTimeUtc).ToUnixTimeMilliseconds();model=$(if ($model) {$model} else {$null});busy=$holders.ContainsKey($file.BaseName)}
}
function Messages($file) {
    if ($file.Length -gt 268435456) { throw 'Claude transcript exceeds the 256 MiB read limit' }
    $stream = [IO.File]::Open($file.FullName, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
    $completeTail = $false
    if ($stream.Length -gt 0) { [void]$stream.Seek(-1, [IO.SeekOrigin]::End); $completeTail = $stream.ReadByte() -eq 10; [void]$stream.Seek(0, [IO.SeekOrigin]::Begin) }
    $reader = New-Object IO.StreamReader($stream, [Text.Encoding]::UTF8)
    $nodes = @{}; $leaf = $null; $order = 0
    try {
        while ($null -ne ($line = $reader.ReadLine())) {
            if ($stream.Position -gt 268435456) { throw 'Claude transcript exceeds the 256 MiB read limit' }
            if ($reader.EndOfStream -and -not $completeTail) { break }
            if ([Text.Encoding]::UTF8.GetByteCount($line) -gt 33554432) { throw 'Claude transcript record exceeds the 32 MiB limit' }
            if (-not $line.Trim()) { continue }
            if ($line.Contains([char]0)) { throw 'Malformed complete record in Claude transcript' }
            try { $row = $line | ConvertFrom-Json } catch {
                throw 'Malformed complete record in Claude transcript'
            }
            if (Field $row 'isSidechain') { continue }
            $uid = Field $row 'uuid'
            if ($uid -isnot [string]) { continue }
            # Forked ancestors may keep their original sessionId. A compaction
            # boundary has no parentUuid; its logicalParentUuid names the last
            # record before it, so the earlier history stays readable.
            $parent = Field $row 'parentUuid'
            $logical = if (-not $parent) { Field $row 'logicalParentUuid' } else { $null }
            $role = Field $row 'type'; $text = ''
            if ($role -notin @('user','assistant','progress','system','attachment')) { continue }
            # The compaction summary is Claude's note to itself, and a background
            # task's notification is Claude Code's: neither is something the user said.
            $main = -not (Field $row 'isMeta') -and -not (Field $row 'teamName') -and -not (Field $row 'isCompactSummary') -and -not (Field $row 'isVisibleInTranscriptOnly') -and -not (IsAutomatic $row)
            if ($role -in @('user','assistant') -and $main) { $text = ContentText (Field (Field $row 'message') 'content'); $leaf = $uid }
            $order++
            $nodes[$uid] = @{id=$uid;parent=$parent;logical=$logical;role=$role;text=$text;main=$main;order=$order;createdAt=(Stamp (Field $row 'timestamp'));stop=$(if ($role -eq 'assistant') { Field (Field $row 'message') 'stop_reason' } else { $null })}
        }
    } finally { $reader.Dispose() }
    $parents = @{}
    foreach ($node in $nodes.Values) { if ($node.parent) { $parents[$node.parent] = $true } }
    $best = -1
    foreach ($terminal in @($nodes.Keys)) {
        if ($parents.ContainsKey($terminal)) { continue }
        $cursor = $terminal; $seen = @{}
        while ($cursor -and $nodes.ContainsKey($cursor) -and -not $seen.ContainsKey($cursor)) {
            $seen[$cursor] = $true; $node = $nodes[$cursor]
            if ($node.role -in @('user','assistant')) {
                if ($node.main -and $node.order -gt $best) { $best = $node.order; $leaf = $cursor }
                break
            }
            $cursor = $node.parent
        }
    }
    $chain = New-Object 'System.Collections.Generic.List[object]'; $visited = @{}
    while ($leaf -and $nodes.ContainsKey($leaf)) {
        if ($visited.ContainsKey($leaf)) { throw 'Claude transcript has a parent cycle' }
        $visited[$leaf] = $true; $node = $nodes[$leaf]
        if ($node.role -in @('user','assistant') -and $node.text) { [void]$chain.Add([ordered]@{id=$node.id;role=$node.role;text=$node.text;createdAt=$node.createdAt;stop=$node.stop}) }
        $leaf = $node.parent
        if (-not $leaf -and $node.logical) {
            # Across a compaction boundary only to a record still in this file, never back.
            $leaf = $node.logical
            if ($visited.ContainsKey($leaf) -or -not $nodes.ContainsKey($leaf)) { $leaf = $null }
        }
    }
    if ($leaf) { throw 'Claude history has a missing parent record; its source transcript is required' }
    $chain.Reverse()
    return @($chain.ToArray())
}
$code = $null
try {
    $holders = Holders
    $files = @(TranscriptFiles)
    if ($Mode -eq 'list') {
        $items = @($files | ForEach-Object { $item = Metadata $_ $holders; if ($null -ne $item) { $item } })
        $counts = @{}
        foreach ($item in $items) { $counts[$item.id] = 1 + $counts[$item.id] }
        $unique = @($items | Where-Object { $counts[$_.id] -eq 1 })
        # Empty files and stubs without a folder are not conversations and not
        # a problem. Only a native ID that names two files is reported.
        $payload = @{threads=$unique;skipped=($items.Count - $unique.Count);incomplete=($files.Count - $items.Count)}
    } else {
        if ($SessionId -notmatch $uuidPattern) { throw 'Invalid Claude session ID' }
        $selected = @($files | Where-Object { $_.BaseName -eq $SessionId })
        $held = $holders[$SessionId]
        if ($selected.Count -eq 0) { $code = 'not_found'; throw 'Claude session was not found; its original transcript is required' }
        if ($selected.Count -ne 1) { throw 'Claude session ID occurs in more than one project; resolve the duplicate first' }
        $item = Metadata $selected[0] $holders
        if ($null -eq $item) { $code = 'not_found'; throw 'Claude session has no valid working folder' }
        $payload = @{thread=$item;busy=($held -eq 'other');mike=($held -in @('mike','mine'));owned=($held -eq 'mine')}
        if ($Mode -eq 'read') {
            $code = 'history'
            $payload.messages = @(Messages $selected[0])
            $code = $null
        }
    }
    $encoded = ConvertTo-Json -InputObject $payload -Compress -Depth 12
    if ([Text.Encoding]::UTF8.GetByteCount($encoded) -gt 8388608) { $code = 'history'; throw 'Claude history exceeds the 8 MiB display limit' }
} catch {
    $failure = @{error=$_.Exception.Message}
    if ($code) { $failure.code = $code }
    $encoded = ConvertTo-Json -InputObject $failure -Compress
}
'HEYMIKE ' + $encoded
