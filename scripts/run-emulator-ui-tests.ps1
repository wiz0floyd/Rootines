<#
.SYNOPSIS
    Boots or reuses a local Android SDK AVD and runs Rootines instrumented UI tests.

.DESCRIPTION
    Supports both headless automated test runs and interactive windowed runs against
    persistent AVDs (such as Rootines_Pixel6_API36 and Rootines_SmallPhone_API36).
    Handles boot readiness polling, keyguard dismissal, animation disabling, Gradle
    connectedDebugAndroidTest execution, and clean emulator shutdown.

.EXAMPLE
    .\scripts\run-emulator-ui-tests.ps1 -AvdName Rootines_Pixel6_API36 -Headless

.EXAMPLE
    .\scripts\run-emulator-ui-tests.ps1 -AvdName Rootines_SmallPhone_API36 -TestClass com.example.RootinesEmulatorSmokeTest -KeepAlive
#>
[CmdletBinding()]
param(
    [string]$AvdName = "Rootines_Pixel6_API36",
    [switch]$Headless,
    [string]$TestClass = "",
    [switch]$KeepAlive,
    [switch]$WipeData,
    [int]$BootTimeoutSeconds = 180
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$sdkRoot = if ($env:ANDROID_HOME) {
    $env:ANDROID_HOME
} elseif ($env:ANDROID_SDK_ROOT) {
    $env:ANDROID_SDK_ROOT
} else {
    "C:\Android\Sdk"
}

$adbPath = Join-Path $sdkRoot "platform-tools\adb.exe"
$emulatorPath = Join-Path $sdkRoot "emulator\emulator.exe"
$gradlewPath = Join-Path $repoRoot "gradlew.bat"

if (-not (Test-Path $adbPath)) {
    throw "adb.exe not found at '$adbPath'. Ensure ANDROID_HOME points to your Android SDK."
}
if (-not (Test-Path $emulatorPath)) {
    throw "emulator.exe not found at '$emulatorPath'. Install the Android SDK 'emulator' package first."
}
if (-not (Test-Path $gradlewPath)) {
    throw "gradlew.bat not found at '$gradlewPath'."
}

function Get-OnlineEmulators {
    $lines = & $adbPath devices 2>$null
    $serials = @()
    foreach ($line in $lines) {
        if ($line -match '^(emulator-\d+)\s+device$') {
            $serials += $Matches[1]
        }
    }
    return $serials
}

function Get-EmulatorAvdName([string]$Serial) {
    $out = & $adbPath -s $Serial emu avd name 2>$null
    if (-not $out) { return "" }
    $firstLine = ($out | Where-Object { $_ -and $_ -notmatch '^OK$' } | Select-Object -First 1)
    if ($firstLine) { return $firstLine.Trim() }
    return ""
}

# Verify hardware acceleration before trying to boot an emulator
$accelOut = (& $emulatorPath -accel-check 2>&1) | Out-String
if ($LASTEXITCODE -ne 0) {
    Write-Error @"
Android Emulator hardware acceleration check failed:
$accelOut
On Windows 11 Pro with Hyper-V enabled, ensure Windows Hypervisor Platform is active:
  Enable-WindowsOptionalFeature -Online -FeatureName HypervisorPlatform -All
and reboot Windows before running emulator tests.
"@
    exit 1
}

# Verify requested AVD exists
$availableAvds = (& $emulatorPath -list-avds 2>$null) | Where-Object { $_ -and $_.Trim().Length -gt 0 }
if ($availableAvds -notcontains $AvdName) {
    $listed = if ($availableAvds) { $availableAvds -join ", " } else { "(none)" }
    throw "AVD '$AvdName' not found. Available AVDs: $listed"
}

$targetSerial = $null
$launchedByScript = $false
$emulatorProcess = $null

try {
    & $adbPath start-server | Out-Null

    # Reuse an already-running emulator matching $AvdName when possible
    foreach ($serial in (Get-OnlineEmulators)) {
        if ((Get-EmulatorAvdName $serial) -eq $AvdName) {
            $targetSerial = $serial
            Write-Host "Reusing already-running emulator '$AvdName' ($targetSerial)."
            break
        }
    }

    if (-not $targetSerial) {
        $existingSerials = @(Get-OnlineEmulators)

        $gpuMode = if ($Headless) { "swiftshader_indirect" } else { "auto" }
        $emuArgs = @(
            "-avd", $AvdName,
            "-gpu", $gpuMode,
            "-no-snapshot-save"
        )
        if ($Headless) {
            $emuArgs += @("-no-window", "-no-audio", "-no-boot-anim")
        }
        if ($WipeData) {
            $emuArgs += "-wipe-data"
        }

        Write-Host "Launching AVD '$AvdName' ($($emuArgs -join ' '))..."
        $emulatorProcess = Start-Process -FilePath $emulatorPath -ArgumentList $emuArgs -PassThru -WindowStyle Hidden
        $launchedByScript = $true

        $deadline = (Get-Date).AddSeconds($BootTimeoutSeconds)
        while ((Get-Date) -lt $deadline) {
            if ($emulatorProcess.HasExited) {
                throw "Emulator process exited prematurely with code $($emulatorProcess.ExitCode)."
            }
            $currentSerials = @(Get-OnlineEmulators)
            $newSerial = $currentSerials | Where-Object { $existingSerials -notcontains $_ } | Select-Object -First 1
            if ($newSerial) {
                $targetSerial = $newSerial
                break
            }
            Start-Sleep -Seconds 2
        }

        if (-not $targetSerial) {
            throw "Timed out waiting for emulator '$AvdName' to come online in adb."
        }

        Write-Host "Emulator online ($targetSerial). Waiting for Android boot completion..."
        while ((Get-Date) -lt $deadline) {
            $bootCompleted = (& $adbPath -s $targetSerial shell getprop sys.boot_completed 2>$null)
            $pmReady = (& $adbPath -s $targetSerial shell pm path android 2>$null)
            if (($bootCompleted -join "").Trim() -eq "1" -and ($pmReady -join "") -match "package:") {
                break
            }
            Start-Sleep -Seconds 2
        }

        $finalBoot = (& $adbPath -s $targetSerial shell getprop sys.boot_completed 2>$null)
        if (($finalBoot -join "").Trim() -ne "1") {
            throw "Timed out after ${BootTimeoutSeconds}s waiting for sys.boot_completed on $targetSerial."
        }
        Write-Host "Emulator '$AvdName' ($targetSerial) booted and ready."
    }

    # Prepare device state for deterministic UI tests
    & $adbPath -s $targetSerial shell wm dismiss-keyguard 2>$null | Out-Null
    & $adbPath -s $targetSerial shell input keyevent 82 2>$null | Out-Null
    & $adbPath -s $targetSerial shell settings put global window_animation_scale 0 2>$null | Out-Null
    & $adbPath -s $targetSerial shell settings put global transition_animation_scale 0 2>$null | Out-Null
    & $adbPath -s $targetSerial shell settings put global animator_duration_scale 0 2>$null | Out-Null
    & $adbPath -s $targetSerial shell svc power stayon true 2>$null | Out-Null

    # Target only this specific emulator serial via ANDROID_SERIAL
    $prevSerial = $env:ANDROID_SERIAL
    $env:ANDROID_SERIAL = $targetSerial

    $gradleArgs = @(":app:connectedDebugAndroidTest")
    if ($TestClass) {
        $gradleArgs += "-Pandroid.testInstrumentationRunnerArguments.class=$TestClass"
    }

    Write-Host "Running Gradle: .\gradlew.bat $($gradleArgs -join ' ') on $targetSerial..."
    Push-Location $repoRoot
    try {
        & $gradlewPath @gradleArgs
        $gradleExit = $LASTEXITCODE
    } finally {
        Pop-Location
        $env:ANDROID_SERIAL = $prevSerial
    }

    $reportPath = Join-Path $repoRoot "app\build\reports\androidTests\connected\debug\index.html"
    if (Test-Path $reportPath) {
        Write-Host "Instrumented test report: $reportPath"
    }

    if ($gradleExit -ne 0) {
        exit $gradleExit
    }
} finally {
    if ($launchedByScript -and -not $KeepAlive -and $targetSerial) {
        Write-Host "Shutting down emulator $targetSerial..."
        & $adbPath -s $targetSerial emu kill 2>$null | Out-Null
        if ($emulatorProcess -and -not $emulatorProcess.HasExited) {
            $null = $emulatorProcess.WaitForExit(15000)
        }
    } elseif ($launchedByScript -and $KeepAlive) {
        Write-Host "Leaving emulator '$AvdName' ($targetSerial) running (-KeepAlive)."
    }
}
