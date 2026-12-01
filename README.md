# Yogi Boost ⚡🔋

<img src="icon_preview.png" width="120" align="right" />

**Your phone's doctor, mechanic and bodyguard.** Yogi Boost tracks the battery's real health and wear, scores the
whole phone, checks integrity with the phone's own security chip, tests every piece of hardware, benchmarks the phone
against itself over months, and cleans honestly. No ads, no account, **no internet permission**.

## 🔋 Battery
1. Live level, current (mA), power (W), temperature, voltage, charge counter, Android health, technology
2. Live current graph
3. **Cycle count**: Android 14+'s official counter, or counted from the log on older phones
4. Charge time remaining (from Android)
5. **Background battery monitor** with a live notification: logs every 1 % (and every 5–15 min) with almost no cost
6. **Measured capacity (mAh)**: charge counter ÷ % added, the median of the last 12 real charges
7. **Battery health %** = measured ÷ design capacity (design read from the system, or typed in)
8. 🆕 **Wear forecast**: a semi-empirical lithium-ion aging model (Arrhenius heat factor + state of charge + cycles)
   that predicts *% capacity lost per year at your habits* and names the main cause
9. Time spent above 40 °C and above 80 % charge
10. **Screen-on and screen-off drain** (%/hour), hours per full charge, and time left now
11. ⚠️ High standby drain detection (an app keeping the phone awake)
12. **Deep-sleep share** since boot
13. 48-hour charts of level (with charging bands) and temperature
14. **Charging sessions**: from → to, mAh added, average mA, max temperature, capacity per session
15. 🆕 **Charging-habits score** (long stays at 100 %, hot charging, deep discharges) with a personal tip
16. **Charge-limit alarm** (70–100 %)
17. **Heat alarm** (38–45 °C)

## 🩺 Health
18. 🆕 **Phone Health Score** (0–100) from battery, storage, temperature, security, performance and upkeep
19. A prioritised "What to do" list with fixes
20. 🆕 **Health timeline**: a daily snapshot with charts of score, battery health % and free storage over months
21. 🆕 **Storage-full forecast** ("full in ~40 days" from the fill trend)
22. 🆕 **Buyer / seller report**: one tap shares an honest report (battery health, cycles, hardware attestation,
    bootloader, root, patch age, storage, hardware test results) for buying or selling a used phone
23. **Weekly check-up** reminder
24. Restart suggestion after 7+ days of uptime, and a low-memory warning

## 📱 Device (real time)
25. Live **CPU speed of every core**, RAM use, thermal status, 🆕 **thermal headroom** (how close to throttling), uptime
26. Chip (SoC), core clusters, instruction sets, readable thermal zones
27. RAM, virtual RAM (zram), low-memory line, storage, per-app heap
28. Display: resolution, density, size, refresh rates, HDR types, wide colour
29. Cameras: megapixels, flash and OIS per lens
30. **Software**: Android and API level, **security patch with its age**, 🆕 **Google Play system update (Mainline)**,
    build, build date, kernel, bootloader, baseband, A/B seamless updates, Treble, WebView, Play services, Play Store
31. All sensors and 17 hardware features (NFC, eSIM, StrongBox, IR, UWB-class radios…)

## 🛡️ Security
32. 🆕 **Integrity verdict** (Strong / Device / Basic / Failed) built from real evidence
33. 🆕 **Hardware key attestation**: the security chip (TEE/StrongBox) signs a fresh key and reports whether the
    bootloader is locked, the verified-boot state, and the OS, vendor and boot patch levels, with the certificate chain
    checked against Google's hardware root. This is the evidence Play Integrity's "strong" verdict is built on.
34. Verified boot (green/yellow/orange), bootloader lock, SELinux
35. Root detection: su binaries, Magisk/KernelSU/APatch, root and hooking apps, test-keys, debug builds
36. 🆕 Hooking and instrumentation detection (Xposed in process, a Frida server on its port), emulator detection
37. Security settings: screen lock, encryption, USB debugging, developer options, patch age, old Android
38. 🆕 **App risk audit**: scores every app for accessibility access, device admin, notification reading (OTP theft),
    drawing over apps, sideloading, sensitive permissions and outdated target SDK, then lists the reasons for each
39. Play Protect shortcut and the official Play Integrity verdict app

> Play Integrity's own verdict can only be decoded by Google's servers, so no offline app can show it truthfully.
> Yogi Boost shows the hardware evidence instead.

## 🧰 Tools
40. **Storage map**: photos, videos, audio, apps, other files, system, free
41. **Biggest app caches** (one tap to that app's Clear cache)
42. **Biggest apps**
43. 🆕 **Sleeping apps**: not opened in 30+ days, with the space you'd free and one-tap uninstall
44. Android's own "Free up space" cleaner, and a cache clear for this app
45. **Screen time per app** (24 h / 7 days)
46. **Hardware test suite** (results go into the buyer report):
    screen colours (dead pixels, burn-in) · touch grid + multi-touch · speaker · earpiece · microphone level ·
    vibration · flashlight · volume buttons · live sensors (tilt, gyro, compass, proximity, light, pressure) · charging port
47. 🆕 **Benchmark against yourself**: single/multi-core CPU, memory GB/s, storage write/read MB/s and random IOPS,
    with history charts (falling storage speed = flash wear)
48. 🆕 **Throttle test**: 60 s full load measures how much speed is kept and the heat rise
49. 🆕 **Charger & cable tester**: real watts into the battery, rated, saved per charger to compare your cables
50. 🆕 **Battery internal-resistance test** (experimental): ΔV/ΔI under a CPU load step, tracked over time
51. Maintenance tips that actually work (and why "RAM booster" apps don't)

🆕 = features that most battery and phone-info apps don't have.

## Honest by design
* No fake "RAM boost": killing apps makes Android restart them and costs more battery.
* No fake "clean all caches": since Android 6 no app can do that; Yogi Boost shows you where the space is instead.
* Estimates are labelled as estimates.

## Building
Put this folder in its own GitHub repository. **Actions** runs the unit tests (`BoostTest.kt`), builds
**YogiBoost.apk** and publishes it as Release `vNN`.
* Package `com.yogi.boost`, Android 6.0+. Signed with the same key as the other Yogi apps. AndroidX core/appcompat only.
* Optional permissions: notifications (alarms), microphone (mic test only), Usage access (app usage and sizes).
