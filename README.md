# Adaptive Bypass

An Android Studio project for the Galaxy S22 Exynos (SM-S901B). The current build is a **read-only diagnostic and monitoring app**. Genuine bypass charging has not been verified on target hardware, so the controller intentionally refuses bypass writes. This is not a simulated bypass implementation.

## What works

- Compose dashboard with live Android battery percentage, temperature, and current readings. Missing sources display as unavailable.
- Diagnostic TXT export with device/kernel/ABI, root probe, Android battery data, thermal zones, Samsung `dumpsys` output, CPU policies, GPU-related path discovery, and read-only root-assisted candidate power-supply/charging interface inventory and values.
- Persistent foreground monitoring notification when explicitly started.
- Pure adaptive hysteresis state machine and a power-path backend boundary that fails closed until a verified implementation is supplied.
- No modifications to kernel/vendor interfaces; no alteration of Samsung thermal protections.

## What is not implemented / verified

- Native Samsung Game Booster integration, compatible PPS identification, GPU utilization, workload foreground detection, USB input power, charging controls, Quick Settings tile, configurable UI profiles/graphs, and genuine hardware bypass are not implemented yet.
- Bypass is **not physically verified**. Merely stopping charge is not bypass. No SM-S901B device was attached during development.
- The workspace did not contain Android SDK components, so the APK is built in GitHub Actions.

## Build

Open this directory in Android Studio (Giraffe or newer), install Android SDK 35, then run `./gradlew assembleDebug`. The resulting APK is `app/build/outputs/apk/debug/app-debug.apk`. Android Studio may generate the Gradle wrapper if absent. The debug APK is signed by the standard local debug key; it is for development installation only.

## Install and collect diagnostics

1. Install the APK on the SM-S901B running Android 16. Allow notification permission if prompted.
2. Connect the PPS charger and wait 30 seconds. Do not use Force bypass; that control deliberately reports unavailable.
3. Tap **Export diagnostic report**, save the TXT file, and share it for review.
4. For expanded root-only interface inventory, use a trusted terminal with temporary root and collect read-only output:

```sh
su -c 'getprop ro.product.model; getprop ro.soc.model; uname -a'
su -c 'find /sys/class/power_supply /sys/class/sec -maxdepth 3 -type f 2>/dev/null'
su -c 'for f in /sys/class/power_supply/*/{type,status,present,online,voltage_now,current_now,temp,capacity,usb_type,real_type,charge_type,input_voltage,input_current_limit,charging_enabled,bypass,direct_charging}; do [ -r "$f" ] && echo "$f: $(cat "$f")"; done'
su -c 'dumpsys battery; dumpsys usb; dumpsys thermalservice'
```

Do not write to any discovered path. The report and complete output should be reviewed against Samsung kernel/vendor source before any control is enabled.

## Bypass verification procedure (after control is independently verified)

Record each phase for at least 10 minutes with the same PPS charger and workload: (1) normal idle, (2) normal intensive workload, (3) bypass idle, (4) bypass intensive workload, (5) normal charging restored. Sample battery current/voltage/temp, USB input voltage/current/power, CPU/GPU load and frequencies every few seconds. Determine current sign empirically by observing normal charging and discharging. Confirm the charger input supplies system load while battery current stays near zero over a sustained interval. Android `NOT_CHARGING` alone is insufficient proof. Stop if temperature or current behaves unexpectedly; never disable thermal protections or force PD profiles.

## CI

`.github/workflows/android.yml` runs state-machine unit tests, builds the debug APK on pushes and pull requests, uploads the APK as a workflow artifact, and attaches it to the `v0.1.0-diagnostics` prerelease tag.
