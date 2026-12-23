$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $root

$javac = (Get-Command javac -ErrorAction SilentlyContinue)
if (-not $javac) { throw '未找到 javac，请安装 JDK 25 并加入 PATH。' }
$jar = (Get-Command jar -ErrorAction SilentlyContinue)
if (-not $jar) { throw '未找到 jar 工具，请安装 JDK 25 并加入 PATH。' }

$buildDir = Join-Path $root 'build'
$classes = Join-Path $buildDir 'classes'
$outDir = Join-Path $buildDir 'libs'
if (Test-Path $buildDir) { Remove-Item -Recurse -Force $buildDir }
New-Item -ItemType Directory -Force -Path $classes, $outDir | Out-Null

$libs = Get-ChildItem (Join-Path $root 'libs') -Filter *.jar -File
if (-not $libs) { throw 'libs/ 目录中没有编译依赖 jar。' }
$classpath = ($libs | ForEach-Object { $_.FullName }) -join ';'

$sources = Get-ChildItem (Join-Path $root 'src\main\java') -Recurse -Filter *.java -File | ForEach-Object { $_.FullName }
Write-Host "编译 $($sources.Count) 个 Java 源文件..."
$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$compileOutput = & $javac.Source -encoding UTF-8 --release 25 -nowarn -cp $classpath -d $classes @sources 2>&1
$compileCode = $LASTEXITCODE
$ErrorActionPreference = $previousErrorAction
if ($compileOutput) { $compileOutput | ForEach-Object { Write-Host $_ } }
if ($compileCode -ne 0) { throw 'javac 编译失败' }

Copy-Item -Path (Join-Path $root 'src\main\resources\*') -Destination $classes -Recurse -Force

$outJar = Join-Path $outDir 'Better_Death-1.0.0.jar'
$ErrorActionPreference = 'Continue'
$jarOutput = & $jar.Source --create --file $outJar -C $classes . 2>&1
$jarCode = $LASTEXITCODE
$ErrorActionPreference = 'Stop'
if ($jarOutput) { $jarOutput | ForEach-Object { Write-Host $_ } }
if ($jarCode -ne 0) { throw '打包失败' }
$size = (Get-Item $outJar).Length
Write-Host ("构建完成: {0} ({1:N0} bytes)" -f $outJar, $size)
