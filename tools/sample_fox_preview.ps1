param([string]$JavaHomePath = 'E:/JAVA/jdk-25.0.2')
$ErrorActionPreference = 'Stop'
$project = (Get-Item -LiteralPath $PSScriptRoot).Parent
$working = Join-Path $project.Parent.FullName 'CAR-Checks/valorant-fox/preview/regrip'
$classes = Join-Path $working 'classes'
$null = [IO.Directory]::CreateDirectory($classes)
$joml = Get-ChildItem -LiteralPath (Join-Path $env:USERPROFILE '.gradle/caches/modules-2/files-2.1/org.joml/joml/1.10.9') -Recurse -Filter 'joml-1.10.9.jar' | Select-Object -First 1
if (!$joml) { throw 'The project JOML 1.10.9 dependency is missing.' }
$client = Join-Path $project.FullName 'build/classes/java/client'
$classpath = [string]::Join([IO.Path]::PathSeparator, @($classes,$client,$joml.FullName))
$source = Join-Path $project.FullName 'src/client/java/dev/apexduet/client'
$sources = @(Get-ChildItem -LiteralPath $source -File -Filter 'FoxBlade*.java' | Where-Object { $_.Name -notin @('FoxBladeEffects.java','FoxBladeItemModel.java','FoxBladeHands.java') } | Select-Object -ExpandProperty FullName)
$sources += Join-Path $source 'ArmFrame.java'
& (Join-Path $JavaHomePath 'bin/javac.exe') '-encoding' 'UTF-8' '-cp' $classpath '-d' $classes @sources (Join-Path $PSScriptRoot 'FoxSample.java')
if ($LASTEXITCODE -ne 0) { throw 'Cannot compile the production sampler.' }
& (Join-Path $JavaHomePath 'bin/java.exe') '-cp' $classpath 'dev.apexduet.client.FoxSample' (Join-Path $working 'frames.bin')
if ($LASTEXITCODE -ne 0) { throw 'Cannot sample the production effect and motion tracks.' }
