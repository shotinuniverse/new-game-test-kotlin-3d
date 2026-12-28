param(
    [ValidateSet('hero','hero_rig','cat','horse','black')] [string]$Model='hero',
    [ValidateSet('doctor','inspect','quick','full','cloth')] [string]$Mode='inspect',
    [string]$Source,
    [ValidateRange(2,60)] [int]$Frames=10,
    [string]$Blender=$env:BLENDER_EXE
)
$ErrorActionPreference='Stop'
if (!$Blender) {
    $Blender=(Get-Command blender.exe -ErrorAction SilentlyContinue).Source
    if (!$Blender) { $Blender='D:\SteamLibrary\steamapps\common\Blender\blender.exe' }
}
if (!(Test-Path -LiteralPath $Blender -PathType Leaf)) { throw 'Set BLENDER_EXE to blender.exe' }
$root=(Resolve-Path "$PSScriptRoot/../..").Path
if ($Mode -eq 'doctor') {
    $version=(& $Blender --version | Select-Object -First 1)
    $folder=Split-Path $Blender
    $minor=[regex]::Match($version,'[0-9]+\.[0-9]+').Value
    $py=Join-Path $folder "$minor/python/bin/python.exe"
    $runner="$HOME/.agents/skills/blender-core/scripts/run_in_blender.py"
    Write-Output "$version | $Blender"
    Write-Output "Bundled Python: $py ($(Test-Path $py))"
    $models=Get-Content "$PSScriptRoot/models.json" -Raw -Encoding UTF8 | ConvertFrom-Json
    foreach ($entry in $models.psobject.Properties) {
        $file=Join-Path $root $entry.Value.file
        Write-Output "$($entry.Name): $(Test-Path $file) $file"
    }
    if ((Test-Path $runner) -and (Test-Path $py)) {
        $tools=(& $py $runner --list) -join ' '
        foreach ($name in 'env_report','garment','rig_check','check_export','texel_density','sculpt_ops') {
            Write-Output "$name $( $tools.Contains($name) )"
        }
    } else { Write-Warning "Optional skill runner not available: $runner" }
    return
}
$dest=Join-Path $root ("notes/production/{0}-{1}-{2}" -f $Model,$Mode,(Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $dest -Force | Out-Null
$log=Join-Path $dest 'blender.log'
$options=@($Model,$Mode,$dest,$Frames)
if ($Source) { $options+=(Resolve-Path -LiteralPath $Source).Path }
Write-Output $dest
$ErrorActionPreference='Continue'
& $Blender -b --factory-startup --disable-autoexec --python-exit-code 1 -P "$PSScriptRoot/studio.py" -- @options *> $log
$code=$LASTEXITCODE
$ErrorActionPreference='Stop'
if ($code -ne 0 -or !(Test-Path "$dest/report.json")) {
    Get-Content $log -Tail 14
    throw "Blender exit $code. See $log"
}
(Get-Content "$dest/report.json" -Encoding UTF8 -Raw | ConvertFrom-Json).summary
