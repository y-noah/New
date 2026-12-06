param([switch]$Offline,[switch]$BundleModels,[switch]$IsolatedInstall,[ValidateSet('models','store','back','reader')][string]$Target='models',[string]$ToolRoot,[string]$NativeRoot)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
# Optional short paths avoid Windows tooling path limits.
if(!$ToolRoot){$ToolRoot=Join-Path $projectRoot '.tools'}
if(!$NativeRoot){$NativeRoot=Join-Path $projectRoot '.tools/native'}
$toolRoot=(Resolve-Path -LiteralPath $ToolRoot).Path
$env:JAVA_HOME=(Get-ChildItem -LiteralPath (Join-Path $toolRoot 'jdk') -Directory | Select-Object -First 1).FullName
$env:ANDROID_HOME=Join-Path $toolRoot 'android-sdk'
$env:ANDROID_USER_HOME=Join-Path $toolRoot 'android-user'
$env:ANDROID_AVD_HOME=Join-Path $toolRoot 'avd'
$env:GRADLE_USER_HOME=Join-Path $toolRoot 'gradle-cache'
$env:Path="$env:JAVA_HOME/bin;"+$env:Path
$runner=if($Target -eq 'reader'){'-PbrowsingExperienceUi'}elseif($Target -eq 'store'){'-PdiscoveryStoreUi'}elseif($Target -eq 'back'){'-PsystemBackUi'}else{'-PlocalAiUi'}
$nativeRoot=(Resolve-Path -LiteralPath $NativeRoot).Path
$nativeSource=Join-Path $nativeRoot 'sources/sentencepiece-31646a467d2051eb904e0b45de3a73e91fe1c1e3'
if(!(Test-Path -LiteralPath (Join-Path $nativeSource 'CMakeLists.txt'))){throw 'Run prepare_native.py with the short native root before building'}
$arguments=@($runner,"-PsentencepieceSource=$nativeSource","-PnativeBuildRoot=$nativeRoot/build",'testDebugUnitTest','assembleDebug','assembleDebugAndroidTest','--console=plain','--max-workers=4')
if($Offline){$arguments+='--offline'}
if($BundleModels){$arguments+='-PbundleLocalModels'}
if($IsolatedInstall){$arguments+='-PisolatedDiscoveryProbe'}
Push-Location $projectRoot
try{& "$toolRoot/gradle-8.11.1/bin/gradle.bat" @arguments;if($LASTEXITCODE -ne 0){throw 'Model probe build failed'}}finally{Pop-Location}
