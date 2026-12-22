<#
.SYNOPSIS
  Compila o Cerberus, mantém só a versão mais recente em dist\ e limpa o lixo da build.
.EXAMPLE
  .\scripts\build.ps1                 # PC e Android
  .\scripts\build.ps1 -Alvo pc
  .\scripts\build.ps1 -SoLimpar       # não compila, só limpa
#>
param(
    [ValidateSet('tudo', 'pc', 'android')][string]$Alvo = 'tudo',
    [switch]$SemTestes,
    [switch]$SoLimpar
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dist = Join-Path $root 'dist'
$staging = Join-Path $root 'dist-novo'

function Remove-ProjectPath([string]$Relative) {
    # Só apaga dentro do projeto, e nunca segue um atalho de pasta para fora dele.
    $full = [IO.Path]::GetFullPath((Join-Path $root $Relative))
    if (-not $full.StartsWith($root + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Caminho fora do projeto: $full"
    }
    if (-not (Test-Path -LiteralPath $full)) { return }
    $item = Get-Item -LiteralPath $full -Force
    if ($item.LinkType) { throw "Não vou apagar um atalho de pasta: $full" }
    Remove-Item -LiteralPath $full -Recurse -Force -Confirm:$false
}

function Clear-BuildTrash {
    foreach ($p in 'build', 'core\build', 'ui\build', 'desktop\build', 'android\build', 'base\build',
        '.gradle', '.kotlin', 'core\.kotlin', 'ui\.kotlin', 'base\.kotlin', '.cache\tmp', 'dist-novo') {
        try { Remove-ProjectPath $p } catch { Write-Warning "Não consegui limpar ${p}: $($_.Exception.Message)" }
    }
    Get-ChildItem -LiteralPath $root -File -Force |
        Where-Object Name -match '^(hs_err_pid|replay_pid).*\.log$' |
        Remove-Item -Force -Confirm:$false
}

function Get-FreeGB([string]$Drive) { [math]::Round((Get-PSDrive $Drive).Free / 1GB, 2) }

$systemDrive = $env:SystemDrive.TrimEnd(':')
$freeBefore = Get-FreeGB $systemDrive

if (-not $SoLimpar) {
    $tasks = @()
    if (-not $SemTestes) { $tasks += ':core:test' }
    if ($Alvo -in 'tudo', 'pc') {
        if (-not $SemTestes) { $tasks += ':desktop:test' }
        $tasks += ':desktop:packageMsi'
    }
    if ($Alvo -in 'tudo', 'android') { $tasks += ':android:assembleRelease' }

    Push-Location $root
    try {
        # Sem daemon: nada fica na memória nem segurando arquivos depois da build.
        & (Join-Path $root 'gradlew.bat') --no-daemon --console=plain @tasks
        if ($LASTEXITCODE -ne 0) { throw "A build falhou (código $LASTEXITCODE). A versão anterior em dist\ foi mantida." }
    } finally { Pop-Location }

    $version = (Select-String -LiteralPath (Join-Path $root 'gradle.properties') -Pattern '^cerberus\.version=(.+)$').Matches[0].Groups[1].Value.Trim()
    Remove-ProjectPath 'dist-novo'
    $null = New-Item -ItemType Directory -Path $staging
    $wanted = @()
    if ($Alvo -in 'tudo', 'pc') {
        $wanted += @{ From = "desktop\build\compose\binaries\main\msi\Cerberus-$version.msi"; To = "Cerberus-$version-windows.msi" }
    }
    if ($Alvo -in 'tudo', 'android') {
        $suffix = if (Test-Path (Join-Path $root 'keystore.properties')) { '' } else { '-teste' }
        $wanted += @{ From = "android\build\outputs\apk\release\Cerberus-$version-release.apk"; To = "Cerberus-$version-android$suffix.apk" }
    }
    foreach ($w in $wanted) {
        $source = Join-Path $root $w.From
        if (-not (Test-Path -LiteralPath $source) -or (Get-Item -LiteralPath $source).Length -lt 100KB) {
            throw "Artefato ausente ou incompleto: $source. A versão anterior em dist\ foi mantida."
        }
        Copy-Item -LiteralPath $source -Destination (Join-Path $staging $w.To)
    }

    # A versão nova já está completa: agora sim a antiga do mesmo tipo sai.
    $null = New-Item -ItemType Directory -Path $dist -Force
    foreach ($w in $wanted) {
        $ext = [IO.Path]::GetExtension($w.To)
        Get-ChildItem -LiteralPath $dist -File | Where-Object { $_.Extension -eq $ext -and $_.Name -like 'Cerberus-*' } |
            Remove-Item -Force -Confirm:$false
        Move-Item -LiteralPath (Join-Path $staging $w.To) -Destination $dist
    }
    Get-ChildItem -LiteralPath $dist -File | Where-Object Name -like 'Cerberus-*' | ForEach-Object {
        '{0}  {1}' -f (Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash.ToLower(), $_.Name
    } | Set-Content -LiteralPath (Join-Path $dist 'SHA256SUMS.txt')
}

Clear-BuildTrash

Write-Host ''
if (Test-Path $dist) {
    Get-ChildItem -LiteralPath $dist -File | ForEach-Object { Write-Host ('  {0,-44} {1,8:N1} MB' -f $_.Name, ($_.Length / 1MB)) }
}
Write-Host ('  Disco {0}: {1} GB livres antes, {2} GB depois' -f $systemDrive, $freeBefore, (Get-FreeGB $systemDrive))
