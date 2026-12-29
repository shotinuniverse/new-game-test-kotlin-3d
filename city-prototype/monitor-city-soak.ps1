param([int]$IntervalSeconds = 5)
$directory = Join-Path (Get-Location) 'client/build/reports/city-soak'
$marker = Join-Path $directory 'render.pid'
$output = Join-Path $directory 'process.csv'
$deadline = (Get-Date).AddMinutes(2)
while (-not (Test-Path -LiteralPath $marker)) {
    if ((Get-Date) -gt $deadline) { throw 'Render process did not start' }
    Start-Sleep -Seconds 1
}
$renderId = [int](Get-Content -LiteralPath $marker)
'utc,pid,cpu_seconds,working_set_bytes,private_bytes' | Set-Content -LiteralPath $output
while (Test-Path -LiteralPath $marker) {
    $process = Get-Process -Id $renderId -ErrorAction SilentlyContinue
    if ($null -eq $process) { break }
    $line = '{0},{1},{2},{3},{4}' -f ([DateTime]::UtcNow.ToString('o')), $renderId, ($process.CPU.ToString('F3',[Globalization.CultureInfo]::InvariantCulture)), $process.WorkingSet64, $process.PrivateMemorySize64
    Add-Content -LiteralPath $output -Value $line
    Start-Sleep -Seconds $IntervalSeconds
}
