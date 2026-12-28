# Builds the installers for Windows (x64 and ARM64) into dist\.
#   powershell -ExecutionPolicy Bypass -File build-installer.ps1 [-Rids win-x64,win-arm64]
# The app is one self-contained file. Layout of the installer: [Setup.exe][zip of the app][zip length, 8 bytes LE]["VSPAYLD1"]
param([string[]]$Rids = @('win-x64', 'win-arm64'))
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path; $dist = Join-Path $root 'dist'; $work = Join-Path $root 'out'
New-Item -ItemType Directory -Force $dist, $work | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
[xml]$props = Get-Content (Join-Path $root 'Directory.Build.props'); $g = $props.Project.PropertyGroup; $version = "$($g.Version)".Trim(); $name = "$($g.Product)".Trim()
$app = Get-ChildItem $root -Directory -Filter '*.App' | Select-Object -First 1
dotnet build (Join-Path $root 'Setup\Setup.csproj') -c Release -nologo -v q
if ($LASTEXITCODE -ne 0) { throw 'setup build failed' }
$stub = Join-Path $root 'Setup\bin\Release\net48\VaultTools.Setup.exe'
foreach ($rid in $Rids) {
    $arch = if ($rid -eq 'win-arm64') { 'ARM64' } else { 'x64' }; $pub = Join-Path $work "publish-$rid"
    if (Test-Path $pub) { Remove-Item -Recurse -Force $pub }
    dotnet publish (Join-Path $app.FullName "$($app.Name).csproj") -c Release -r $rid --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -p:DebugType=none -p:DebugSymbols=false -o $pub -nologo -v q
    if ($LASTEXITCODE -ne 0) { throw "publish $rid failed" }
    Get-ChildItem $pub -Recurse -Include *.pdb, *.xml | Remove-Item -Force
    $exe = @(Get-ChildItem $pub -Filter *.exe); if ($exe.Count -ne 1) { throw 'one program expected' }
    Rename-Item $exe[0].FullName "$name.exe"
    $zip = Join-Path $work "app-$rid.zip"; if (Test-Path $zip) { Remove-Item -Force $zip }
    [System.IO.Compression.ZipFile]::CreateFromDirectory($pub, $zip, [System.IO.Compression.CompressionLevel]::Optimal, $false)
    $out = Join-Path $dist "$($name -replace ' ', '-')-$version-Windows-$arch-setup.exe"; $fs = [System.IO.File]::Create($out)
    try {
        $b = [System.IO.File]::ReadAllBytes($stub); $fs.Write($b, 0, $b.Length); $z = [System.IO.File]::ReadAllBytes($zip); $fs.Write($z, 0, $z.Length)
        $fs.Write([BitConverter]::GetBytes([long]$z.Length), 0, 8); $fs.Write([System.Text.Encoding]::ASCII.GetBytes('VSPAYLD1'), 0, 8)
    } finally { $fs.Close() }
    Write-Host "$out  $([math]::Round((Get-Item $out).Length / 1MB, 1)) MB  sha256 $((Get-FileHash $out -Algorithm SHA256).Hash.ToLower())"
}
