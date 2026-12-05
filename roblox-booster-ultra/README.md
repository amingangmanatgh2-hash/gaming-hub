# ROBLOX BOOSTER ULTRA ⚡

**Native Android performance companion for Roblox — version 1.0.0**

A premium black & red gaming dashboard that turns your phone into a focused Roblox gaming device. Every button performs a real, documented action. Every displayed metric comes from a real system API.

- **Package:** `com.amin.robloxbooster`
- **Min SDK:** Android 8.0 (API 26) — tuned for low-end phones (e.g. Samsung Galaxy A13)
- **Stack:** 100% native Kotlin, Jetpack Compose, no WebView, no root

---

## Features

| Area | What it really does |
|---|---|
| 🎛 **Floating Gaming Panel** | Official Android overlay (`SYSTEM_ALERT_WINDOW`). Circular launcher → draggable panel with minimize/close, live RAM/CPU/battery/ping, one-tap cache cleanup, session timer, Roblox quick-launch. Runs as a **visible foreground service** — nothing hidden. |
| 🧠 **Performance Center** | Live RAM (`ActivityManager`), CPU % (sampled from `/proc/stat`), battery % + temperature (`BatteryManager`), SoC thermal zone when readable, device info, background activity overview (UsageStats, after you grant access), **one-tap cleanup of this app's own cache only**. |
| 🎯 **FPS Center** | Real FPS of the booster UI via `Choreographer` frame callbacks, frame-time graph with 16.7/33.3 ms guides, history, stability score. Explains honestly why **Roblox's own FPS cannot be read through public Android APIs**, and offers to open manufacturer game tools (Samsung Game Booster, etc.) when installed. |
| 🌐 **Network Center** | Live connection state (`ConnectivityManager`), ICMP/TCP ping with packet-loss, download & upload speed tests (Cloudflare public endpoints), Wi-Fi vs mobile detection, stability graph, DNS resolution timing. **Clearly separates internet ping from Roblox server ping** (Roblox reports its own in-game). |
| 🖼 **Graphics Center** | Professional Low / Medium / High / Ultra guides: FPS stability, resolution & display, battery saving, refresh rate, step-by-step Roblox in-game settings. Saves your profile + copies a checklist. **Never edits Roblox's private files.** |
| 🚀 **Game Launcher** | Detects `com.roblox.client`, shows install status + version + last launch (UsageStats or local record), launches Roblox, opens Android app settings, quick return to the floating panel. |
| ⏱ **Gaming Dashboard** | Device name, RAM, CPU, battery, temperature, network, computed performance status (documented thresholds), session timer, quick actions. |
| ⚙ **Extras** | Panel size/opacity/FPS badge, notification controls, session milestones, auto/system dark mode, settings backup & restore (JSON via the system file picker), 6 accent colors, haptics, sound effects with mute, Persian **RTL** + English. |

## What this app NEVER does

- ❌ No WebView · ❌ No root · ❌ No memory injection / exploits / anti-cheat bypass
- ❌ No hidden background services (the panel is a **visible** foreground service)
- ❌ No clearing other apps' private memory · ❌ No forcing CPU/GPU beyond device limits
- ❌ No claiming to change Roblox's private graphics files
- ✅ Only necessary permissions, each with an explanation in-app

---

## Install the APK

1. Open the **[latest GitHub Release](https://github.com/amingangmanatgh2-hash/gaming-hub/releases)** of this repository (filter: `rbu-v*` tags).
2. Download `RobloxBoosterUltra-v1.0.0.apk`.
3. Open the file on your phone → allow **Install unknown apps** for your browser/file manager if prompted.
4. First launch: grant **Display over other apps** when the floating panel asks (required for the overlay).

## Build it yourself

### GitHub Actions (automatic)

The workflow [`.github/workflows/roblox-booster-ultra.yml`](.github/workflows/roblox-booster-ultra.yml) runs on any push touching `roblox-booster-ultra/**`, on `workflow_dispatch`, and on `rbu-v*` tags:

1. JDK 17 + Android SDK 34 + Gradle 8.9
2. `gradle :app:assembleRelease` (signed when secrets are set)
3. Uploads `RobloxBoosterUltra-v1.0.0.apk` as a workflow artifact
4. On `rbu-v*` tags: creates a **GitHub Release** with the APK attached

### Local (Android Studio)

```bash
cd roblox-booster-ultra
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:assembleRelease    # release APK (set env vars below to sign)
```

Release signing environment variables (optional for local builds):

| Variable | Meaning |
|---|---|
| `RELEASE_KEYSTORE_PATH` | Path to `.p12` / `.jks` keystore |
| `RELEASE_KEYSTORE_PASSWORD` | Keystore password |
| `RELEASE_KEY_ALIAS` | Key alias |
| `RELEASE_KEY_PASSWORD` | Key password |

If unset, the release build is still produced (unsigned) so CI never hard-fails.

## Troubleshooting

| Symptom | Fix |
|---|---|
| Panel won't appear | Settings → Apps → Roblox Booster Ultra → **Display over other apps** → Allow. Re-tap *Floating panel*. |
| Panel disappears after a while | Disable battery optimization for this app (Settings → *Keep panel alive*) or exclude it from "Sleeping apps" on Samsung. |
| Notification permission prompt (Android 13+) | Allow it if you want session milestone reminders. The panel's own low-priority notification is required by Android while the panel runs. |
| CPU shows **N/A** | Some OEM kernels hide `/proc/stat` from apps. The app shows N/A instead of faking a number. |
| Ping always fails | Some networks block ICMP. The app automatically falls back to TCP connect timing (shown as `tcp`). |
| Speed test fails | Needs internet access to `speed.cloudflare.com`. Check firewall/VPN. |
| Usage overview empty | Grant **Usage access** (the button in Performance Center opens the system screen). |
| Persian stays English after switching | The app recreates itself to apply the locale. If not, close it from Recents and reopen. |
| Install blocked (Play Protect) | Tap **More details → Install anyway** — the APK is self-signed. |

## Permissions (and why)

| Permission | Why |
|---|---|
| `SYSTEM_ALERT_WINDOW` | The floating gaming panel (official overlay API) |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the visible panel alive while gaming |
| `POST_NOTIFICATIONS` | Visible panel notification + optional session reminders |
| `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE` | Ping, speed test, DNS, live connection status |
| `VIBRATE` | Haptic feedback |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | **Optional** — only if you tap "Keep panel alive" |

Usage access is optional and only unlocks the background-activity overview.

---

## راهنمای فارسی 🇮🇷

**روبلاکس بوستر اولترا** یک همراه عملکرد بومی اندروید برای روبلاکس است؛ بدون WebView، بدون روت و بدون هیچ‌گونه دست‌کاری در حافظه یا فایل‌های خصوصی روبلاکس.

### نصب
1. از بخش **Releases** همین مخزن، فایل `RobloxBoosterUltra-v1.0.0.apk` را دانلود کنید.
2. روی گوشی باز کنید و در صورت نیاز «نصب از منابع ناشناس» را مجاز کنید.
3. برای پنل شناور، مجوز **نمایش روی برنامه‌های دیگر** را یک بار بدهید.

### قابلیت‌ها
- پنل شناور رسمی اندروید با درگ، بزرگ/کوچک و دکمه‌های واقعی
- مرکز عملکرد: حافظه، پردازنده، باتری، دما و پاک‌سازی فقط کش همین برنامه
- مرکز فریم: FPS واقعی رابط برنامه با Choreographer و توضیح صادقانه دربارهٔ غیرقابل‌خواندن بودن FPS روبلاکس
- مرکز شبکه: پینگ، اتلاف بسته، سرعت دانلود/آپلود و DNS با تفکیک شفاف «پینگ اینترنت» و «پینگ سرور بازی»
- مرکز گرافیک: پروفایل‌های کم/متوسط/زیاد/اولترا و راهنمای تنظیمات داخل بازی
- لانچر روبلاکس، داشبورد گیمینگ، تایمر سشن، پشتیبانی فارسی/RTL، رنگ‌های تأکیدی، لرزش و صدا

### امنیت
بدون تزریق حافظه، بدون اکسپلویت، بدون دور زدن ضدتقلب، بدون سرویس پنهان. همهٔ مجوزها با توضیح درون‌برنامه‌ای درخواست می‌شوند.

### عیب‌یابی
- پنل نمایش داده نشد → «نمایش روی برنامه‌های دیگر» را از تنظیمات اندروید فعال کنید
- پنل بسته شد → بهینه‌سازی باتری را برای برنامه غیرفعال کنید (تنظیمات ← زنده نگه داشتن پنل)
- عدد پردازنده N/A شد → برخی سیستم‌عامل‌ها دسترسی `/proc/stat` را می‌بندند؛ برنامه عدد جعلی نشان نمی‌دهد
- پینگ کار نکرد → به‌صورت خودکار به TCP برمی‌گردد (نشان `tcp`)

---

## Project layout

```
roblox-booster-ultra/
├── app/src/main/java/com/amin/robloxbooster/
│   ├── MainActivity.kt            # locale, permissions, Compose host
│   ├── MainViewModel.kt           # live metrics hub
│   ├── data/                      # Monitors, NetMonitors, FpsMeter, Prefs…
│   ├── overlay/                   # FloatingPanelService (official overlay)
│   └── ui/                        # theme, components, 7 screens
└── app/src/main/res/              # strings (en + fa), adaptive icon, splash
```

## License

See [LICENSE](LICENSE). Built for personal, fair-play use with Roblox.
