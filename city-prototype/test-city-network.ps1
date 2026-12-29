param([string]$BaseUrl = 'http://127.0.0.1:18081', [int]$Rounds = 50)
$ErrorActionPreference = 'Stop'
if ($BaseUrl -notmatch '^http://(127\.0\.0\.1|localhost):\d+$') { throw 'Only loopback servers are supported' }
Add-Type -AssemblyName System.Net.Http
$handler = [System.Net.Http.HttpClientHandler]::new()
$handler.UseProxy = $false
$http = [System.Net.Http.HttpClient]::new($handler)
$http.Timeout = [TimeSpan]::FromSeconds(60)
$latencies = [System.Collections.Generic.List[double]]::new()
$bytesIn = 0L
$bytesOut = 0L
$clients = @()
function Send-Request($Path, $Body, $Token, $Game = $false) {
    $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::Post, ($BaseUrl + $Path))
    $request.Content = [System.Net.Http.StringContent]::new($Body, [Text.Encoding]::UTF8, 'text/plain')
    if ($Token) { $request.Headers.TryAddWithoutValidation('Authorization', ('Bearer ' + $Token)) | Out-Null }
    if ($Game) { $request.Headers.TryAddWithoutValidation('X-Game-Protocol', '13') | Out-Null }
    $watch = [Diagnostics.Stopwatch]::StartNew()
    try {
        $response = $http.SendAsync($request).GetAwaiter().GetResult()
        try {
            $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if (-not $response.IsSuccessStatusCode) { throw ('HTTP ' + [int]$response.StatusCode + ': ' + $text) }
            if ($Game) {
                $latencies.Add($watch.Elapsed.TotalMilliseconds)
                $script:bytesIn += [Text.Encoding]::UTF8.GetByteCount($text)
                $script:bytesOut += [Text.Encoding]::UTF8.GetByteCount($Body)
            }
            return $text
        } finally { $response.Dispose() }
    } finally { $request.Dispose() }
}
try {
    for ($i=0; $i -lt 2; $i++) {
        $guest = Send-Request '/auth/guest' '' $null
        $values = @{}
        foreach ($line in ($guest -split "`n")) {
            if ($line -match '^([^=]+)=(.*)$') { $values[$Matches[1]] = $Matches[2].TrimEnd() }
        }
        if (-not $values.token) { throw 'Missing guest token' }
        $frame = (Send-Request '/game' 'JOIN' $values.token $true | ConvertFrom-Json).snapshot
        if ($frame.siteProfile -ne 'CITY') { throw ('Unexpected profile: ' + $frame.siteProfile) }
        $own = $frame.players | Where-Object id -eq $frame.selfId | Select-Object -First 1
        if (-not $own) { throw 'Missing own player' }
        $clients += [pscustomobject]@{ token=$values.token; id=$frame.selfId; player=$own; frame=$frame }
    }
    for ($round=0; $round -lt $Rounds; $round++) {
        Start-Sleep -Milliseconds 60
        foreach ($client in $clients) {
            $p = $client.player
            $x = ([double]$p.x + 0.05).ToString('R',[Globalization.CultureInfo]::InvariantCulture)
            $y = ([double]$p.y).ToString('R',[Globalization.CultureInfo]::InvariantCulture)
            $z = ([double]$p.z).ToString('R',[Globalization.CultureInfo]::InvariantCulture)
            $yaw = ([double]$p.yaw).ToString('R',[Globalization.CultureInfo]::InvariantCulture)
            $command = 'POSE {0} {1} {2} {3} {4} {5}' -f $client.id,$x,$y,$z,$yaw,$p.respawnCount
            $frame = (Send-Request '/game' $command $client.token $true | ConvertFrom-Json).snapshot
            if ($frame.siteProfile -ne 'CITY' -or $frame.selfId -ne $client.id) { throw 'Invalid city snapshot' }
            $client.player = $frame.players | Where-Object id -eq $client.id | Select-Object -First 1
            $client.frame = $frame
            if (-not $client.player) { throw 'Missing own player' }
        }
    }
    $sorted = @($latencies | Sort-Object)
    $report = [pscustomobject]@{
        clients=2; rounds=$Rounds; requests=$sorted.Count
        mean_ms=[math]::Round(($latencies | Measure-Object -Average).Average,2)
        p50_ms=[math]::Round($sorted[[int][math]::Floor(($sorted.Count-1)*.5)],2)
        p95_ms=[math]::Round($sorted[[int][math]::Floor(($sorted.Count-1)*.95)],2)
        p99_ms=[math]::Round($sorted[[int][math]::Floor(($sorted.Count-1)*.99)],2)
        max_ms=[math]::Round($sorted[-1],2)
        response_body_bytes=$bytesIn; request_body_bytes=$bytesOut
    }
    $directory = Join-Path (Get-Location) 'server/build'
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
    $report | ConvertTo-Json | Set-Content (Join-Path $directory 'city-network-report.json')
    $report
} finally {
    foreach ($client in $clients) {
        try { Send-Request '/game' ('LEAVE ' + $client.id) $client.token $true | Out-Null }
        catch { Write-Warning ('Leave failed: ' + $_.Exception.Message) }
    }
    $http.Dispose()
}
