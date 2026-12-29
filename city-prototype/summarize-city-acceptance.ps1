param([string]$ReportDir = 'client/build/reports/city-soak')
$ErrorActionPreference = 'Stop'
$culture = [Globalization.CultureInfo]::InvariantCulture
function Percentile($Values, [double]$P) {
    $sorted = @($Values | Sort-Object)
    if ($sorted.Count -eq 0) { return $null }
    return [math]::Round([double]$sorted[[int][math]::Floor(($sorted.Count-1)*$P)],3)
}
function Number($Value) { [double]::Parse([string]$Value,$culture) }
$frames = @(Import-Csv (Join-Path $ReportDir 'frames.csv'))
$population = @(Import-Csv (Join-Path $ReportDir 'population.csv'))
$circle = @($frames | Where-Object phase -eq 'circle')
$result = [ordered]@{
    frame_windows = $circle.Count
    median_mean_ms = Percentile @($circle | ForEach-Object { Number $_.mean_ms }) .5
    median_window_p95_ms = Percentile @($circle | ForEach-Object { Number $_.p95_ms }) .5
    median_window_p99_ms = Percentile @($circle | ForEach-Object { Number $_.p99_ms }) .5
    worst_frame_ms = Percentile @($circle | ForEach-Object { Number $_.max_ms }) 1
    peak_heap_bytes = Percentile @($frames | ForEach-Object { Number $_.heap_bytes }) 1
    peak_direct_bytes = Percentile @($frames | ForEach-Object { Number $_.direct_bytes }) 1
    max_loaded_chunks = Percentile @($frames | ForEach-Object { Number $_.loaded }) 1
    max_chunk_failures = Percentile @($frames | ForEach-Object { Number $_.failed }) 1
    active_residents_peak = Percentile @($population | ForEach-Object { Number $_.active_residents }) 1
    drawn_residents_peak = Percentile @($population | ForEach-Object { Number $_.drawn_residents }) 1
    simulation_p95_ms = Percentile @($population | ForEach-Object { Number $_.simulation_ms }) .95
    snapshot_p95_bytes = Percentile @($population | ForEach-Object { Number $_.snapshot_bytes }) .95
}
$json = $result | ConvertTo-Json
$json | Set-Content (Join-Path $ReportDir 'acceptance-summary.json') -Encoding utf8
$json
