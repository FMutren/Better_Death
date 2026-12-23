$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

& (Join-Path $root 'build.ps1')

$javac = (Get-Command javac -ErrorAction SilentlyContinue)
if (-not $javac) { throw '未找到 javac，请安装 JDK 25 并加入 PATH。' }
$java = (Get-Command java -ErrorAction SilentlyContinue)
if (-not $java) { throw '未找到 java，请安装 JDK 25 并加入 PATH。' }

$testClasses = Join-Path $root 'build\test-classes'
New-Item -ItemType Directory -Force -Path $testClasses | Out-Null
$classpath = Join-Path $root 'build\classes'

Write-Host '编译自测类...'
$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$compileOutput = & $javac.Source -encoding UTF-8 --release 25 -nowarn -cp $classpath -d $testClasses (Join-Path $root 'tools\HealthRulesTest.java') 2>&1
$compileCode = $LASTEXITCODE
$ErrorActionPreference = $previousErrorAction
if ($compileOutput) { $compileOutput | ForEach-Object { Write-Host $_ } }
if ($compileCode -ne 0) { throw '自测类编译失败' }

Write-Host '运行自测...'
$ErrorActionPreference = 'Continue'
$testOutput = & $java.Source -cp "$classpath;$testClasses" top.fmutren.betterdeath.test.HealthRulesTest 2>&1
$testCode = $LASTEXITCODE
if ($testOutput) { $testOutput | ForEach-Object { Write-Host $_ } }
if ($testCode -ne 0) { throw '自测失败' }
