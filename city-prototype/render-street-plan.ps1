$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Add-Type -AssemblyName System.Drawing
$source = Get-Content (Join-Path $root 'shared/src/main/kotlin/game/shared/CityStreets.kt')
$streets = @()
foreach ($line in $source) {
    if ($line -notmatch '^\s*Street\(') { continue }
    $points = [regex]::Matches($line, 'CityPoint\((-?[\d.]+)f,(-?[\d.]+)f\)')
    $streets += @{ points=$points; primary=$line.Contains(',true,') }
}
$houses = @(
    foreach ($file in Get-ChildItem (Join-Path $root 'shared/src/main/resources/city-facades') -Filter '*.json') {
        Get-Content $file.FullName -Raw | ConvertFrom-Json
    }
)
$width=1600
$height=1050
$bitmap=[System.Drawing.Bitmap]::new($width,$height)
$graphics=[System.Drawing.Graphics]::FromImage($bitmap)
$graphics.SmoothingMode=[System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$graphics.Clear([System.Drawing.Color]::FromArgb(218,211,187))
$scale=0.46
function ScreenPoint([double]$x,[double]$z) {
    return [System.Drawing.PointF]::new([float](800+$x*$scale),[float](390+$z*$scale))
}
$mapSource=Get-Content (Join-Path $root 'city-prototype/city.js') -Raw
foreach ($river in [regex]::Matches($mapSource, 'river\(([\d, -]+)\)')) {
    $numbers=@($river.Groups[1].Value.Split(',') | ForEach-Object { [double]$_.Trim() })
    if ($numbers.Length -lt 5) { continue }
    $points=[System.Collections.Generic.List[System.Drawing.PointF]]::new()
    for ($i=1; $i+1 -lt $numbers.Length; $i+=2) {
        $points.Add((ScreenPoint (($numbers[$i]-1900)*200/366) (($numbers[$i+1]-893)*200/366)))
    }
    $pen=[System.Drawing.Pen]::new([System.Drawing.Color]::FromArgb(66,121,131),[float]($numbers[0]*200/366*$scale))
    $pen.StartCap=[System.Drawing.Drawing2D.LineCap]::Round
    $pen.EndCap=[System.Drawing.Drawing2D.LineCap]::Round
    $pen.LineJoin=[System.Drawing.Drawing2D.LineJoin]::Round
    $graphics.DrawLines($pen,$points.ToArray())
    $pen.Dispose()
}
$brush=[System.Drawing.SolidBrush]::new([System.Drawing.Color]::FromArgb(169,150,117))
foreach ($house in $houses) {
    $points = [System.Drawing.PointF[]]@($house.q | ForEach-Object { ScreenPoint $_[0] $_[1] })
    if ($points.Length -eq 4) { $graphics.FillPolygon($brush,$points) }
}
foreach ($street in $streets) {
    $color = if ($street.primary) { [System.Drawing.Color]::Black } else { [System.Drawing.Color]::Firebrick }
    $pen=[System.Drawing.Pen]::new($color, $(if ($street.primary) { 2.8 } else { 1.4 }))
    $points=[System.Drawing.PointF[]]@($street.points | ForEach-Object {
        ScreenPoint ([double]$_.Groups[1].Value) ([double]$_.Groups[2].Value)
    })
    if ($points.Length -ge 2) { $graphics.DrawLines($pen,$points) }
    $pen.Dispose()
}
$out=Join-Path $root 'client/build/reports/city-street-plan.png'
[System.IO.Directory]::CreateDirectory((Split-Path $out -Parent)) | Out-Null
$bitmap.Save($out,[System.Drawing.Imaging.ImageFormat]::Png)
$brush.Dispose()
$graphics.Dispose()
$bitmap.Dispose()
Write-Output $out
