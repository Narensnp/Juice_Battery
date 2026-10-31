# Juice ⚡

Juice shows the battery of every device around your phone in one place: **this phone**, your **AirPods** (left, right *and* case), your **Samsung Galaxy Fit3** (if it shares its battery) and any other Bluetooth device that reports a level. It runs quietly in the background, logs history, warns you before things run flat, and has a home‑screen widget.

Built for a Samsung Galaxy S26 Ultra, works on any Android 10+ phone.

---

## Features

| | |
|---|---|
| **Dashboard** | Your phone in the middle with connected devices orbiting it, each with an animated, glowing battery ring. Below it, one card per device with name, icon, %, charging state, where the value came from (“Official”, “System”, “AirPods broadcast”) and “last seen” for disconnected devices. |
| **AirPods card** | Two pods and a case, each with its own mini ring, in‑ear indicators, charging bolts and “case updated 12 min ago”. |
| **Device detail** | 24 h / 7‑day history chart (drag to scrub), estimated time remaining from the recent drain rate, connection history, and per‑device settings: custom name, alert threshold, hide, charge‑reminder mode, forget. |
| **Charge reminders** | For devices that don’t share their battery (like a Fit3): tap **Just charged** when you take it off the charger. Juice learns your typical days between charges and reminds you a day before it’s likely to run out: *“Charged 4 days ago · usually lasts ~9 days”*. |
| **Alerts** | Low battery (default 20 %, per‑device thresholds) and optional “fully charged”, each sent at most once per discharge / charge cycle. |
| **AirPods case popup** | Open the case near your phone and a heads‑up notification shows left, right and case battery, like on an iPhone. |
| **Connection log** | Every connect / disconnect from `ACL_CONNECTED` / `ACL_DISCONNECTED`. |
| **History** | Readings stored in Room whenever they change, plus 30‑minute snapshots. Kept for 30 days. |
| **Widget** | All devices with their levels, AirPods as L / R / Case, reminder devices as “4 days since charge”. Tap to open Juice. |
| **Diagnostics** | For every device: which sources were tried and whether each one worked — this is how you find out whether your Fit3 shares its battery. Also Bluetooth / permission status, scan status and the last 40 readings. |
| **Settings** | Monitoring mode, alert thresholds, AirPods signal threshold and model, case popup, reminder defaults, theme (dark / light / system), °C / °F, battery‑optimization shortcut. |

Design: dark‑first “energy” theme with deep backgrounds and glowing rings (optional light theme). Battery colours are green above 50 %, amber 20–50 %, red below 20 % — always paired with the number and a battery icon, never colour alone. Charging rings have a flowing highlight, low rings pulse slowly, reminder devices get a segmented “days since charge” ring. Spring animations, rolling numbers, light haptics, edge‑to‑edge layout, content descriptions and font scaling throughout. Custom adaptive (and themed) app icon.

---

## How battery readings are obtained

Every reading remembers its source and shows it as a small label. Every source is wrapped in `try/catch`: when one fails Juice records it in Diagnostics and falls back to the others — it never crashes because of a source.

When several sources report the same device, the unified list is de‑duplicated by Bluetooth address and the most reliable source wins: **Official > System > AirPods broadcast**.

### 1 · Official — Bluetooth Battery Service (most reliable)

* For Bluetooth LE devices that are **already connected** (keyboards, mice, controllers, fitness bands, some headphones), Juice opens its *own* GATT client with `connectGatt(…, TRANSPORT_LE)`, looks for the Battery Service `0x180F` / Battery Level `0x2A19`, reads it and subscribes to notifications when supported.
* Android reference‑counts GATT clients, so closing Juice’s client never drops the device’s link to the phone or to its companion app (e.g. Galaxy Wearable). Connections are closed right after the read unless notifications are on; subscriptions are closed when the device disconnects or monitoring stops.
* One device is handled at a time; devices without the service are remembered and not asked again until they reconnect.
* **Limitation:** many devices hide the service or only allow their own app to read it. Classic‑only devices (most headphones) don’t have it — that’s what source 2 is for.

### 2 · System — Android’s own battery value (unofficial)

* `BluetoothDevice.getBatteryLevel()` called through reflection for each connected device (`-1` = unknown), plus the `android.bluetooth.device.action.BATTERY_LEVEL_CHANGED` broadcast (extra `android.bluetooth.device.extra.BATTERY_LEVEL`) registered at runtime.
* This is what Android’s own Bluetooth settings show. It’s filled in by headsets (HFP battery reports), the Battery Service and some vendor protocols.
* **Limitation:** it’s a hidden API and may be blocked in a future Android version. If that happens, Juice notes it once in Diagnostics and keeps using the broadcast and the other sources.

### 3 · AirPods broadcast

* Juice scans for BLE advertisements with Apple’s manufacturer ID `0x004C` (a `ScanFilter` on the Proximity Pairing message type) and decodes: model, left / right / case battery (0–10 → ×10 %, 15 = unknown), charging flags, lid state and in‑ear status. The “primary pod” bit is used so left and right are never swapped.
* Values come in 10 % steps and are shown honestly as e.g. “70 %”.
* The case battery usually only updates while the lid is open, so Juice keeps the last known value with a “last updated” time.
* **Ignoring other people’s AirPods:** only broadcasts stronger than the RSSI threshold are accepted (adjustable, default −65 dBm); while your AirPods are connected to the phone a slightly looser limit is used; you can pick your model during setup; and when two different sets are heard at once the much stronger one wins.
* Low‑latency scanning while Juice is on screen, low‑power scanning in the background.
* **Limitation:** some newer models encrypt part of the message; battery and lid data are still readable, but model IDs for the very newest models are best‑effort — “Any model” always works.

### Galaxy Fit3

The Galaxy Fit3 runs a real‑time OS and can’t run third‑party apps, so only sources 1 and 2 can work. Juice detects it by name (“Galaxy Fit3”) and tries both automatically:

* If either works you get a live percentage.
* If neither works, the Fit3 card says **“This device doesn’t share its battery with other apps”** and switches to charge reminders automatically (you can change that per device: Auto / On / Off).

Open **Diagnostics** to see exactly what happened for your Fit3 (e.g. *Official: Not supported — the device doesn’t expose the Battery Service to other apps; System: No data — Android reports −1*).

### This phone

Level, charging state (wired / USB / wireless) and temperature come from `ACTION_BATTERY_CHANGED` (`BatteryManager`).

---

## Background monitoring

* A foreground service of type **`connectedDevice`** (Android 14+ rules, `FOREGROUND_SERVICE_CONNECTED_DEVICE`) with a quiet, minimum‑priority notification such as “AirPods 70% · Phone 82%”.
* Started only after the Bluetooth permission is granted; restarted after a reboot (`BOOT_COMPLETED`) or an app update if monitoring is on.
* **Monitoring mode:** *Always* (low‑power scan all the time so the case popup works before the AirPods connect) or *Only when a device is connected* (scans only while some Bluetooth device is connected).
* Charge reminders and history snapshots use **WorkManager** and don’t need the service.

## Permissions

| Permission | Why |
|---|---|
| `BLUETOOTH_CONNECT` | Read connected devices and their battery. |
| `BLUETOOTH_SCAN` (`neverForLocation`) | Hear AirPods broadcasts. Juice never derives your location. |
| `ACCESS_FINE_LOCATION` (max SDK 30) | Only needed for BLE scanning on Android 10–11. |
| `POST_NOTIFICATIONS` | Alerts, reminders and the case popup. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE` | Background monitoring. |
| `RECEIVE_BOOT_COMPLETED` | Restart monitoring after a reboot. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | The “Exclude Juice” shortcut. |

Each permission is requested when first needed with a plain‑language explanation, in a short onboarding: **welcome → Bluetooth → notifications → battery optimization → pick your AirPods**. Juice has no internet permission; all data stays on the phone.

---

## Install and run

**You need:** the latest stable **Android Studio** (it must support Android Gradle Plugin 9.4) and a USB cable. Android Studio brings its own JDK.

1. Unzip the project and choose **File ▸ Open** in Android Studio, selecting the `Juice` folder.
2. Let Gradle sync. The first sync downloads Gradle 9.8.0 and all libraries. If Android Studio asks to install **Android SDK Platform 37** or Build Tools, accept.
3. On the phone: **Settings ▸ About phone ▸ Software information**, tap **Build number** seven times, then enable **Developer options ▸ USB debugging**. Connect the phone and allow the debugging prompt.
4. Pick your phone in the device drop‑down and press **Run ▶**.
5. Walk through the onboarding (Bluetooth, notifications, battery optimization, your AirPods model).

### Toolchain

| | Version |
|---|---|
| Android Gradle Plugin | 9.4.0 (built‑in Kotlin) |
| Gradle | 9.8.0 |
| Kotlin + Compose compiler plugin | 2.4.20 |
| KSP | 2.3.12 |
| Compose BOM | 2026.09.00 (Material 3) |
| compileSdk / targetSdk / minSdk | 37 / 37 / 29 |
| Room / DataStore / WorkManager / Glance | 2.8.5 / 1.3.0 / 2.12.0 / 1.2.0 |

AGP 9 compiles Kotlin itself, so the `org.jetbrains.kotlin.android` plugin is not applied; the root `build.gradle.kts` pins the Kotlin Gradle Plugin to the same version as the Compose compiler (keep the two in sync if you update Kotlin).

---

## Architecture

MVVM with manual dependency injection.

```
com.juice.battery
├── AppContainer, JuiceApp, MainActivity        – DI container, app entry points
├── bluetooth/                                  – the battery sources
│   ├── BluetoothCenter       adapter state, connected devices, ACL events
│   ├── GattBatteryReader     Source 1 (Official)
│   ├── SystemBatteryReader   Source 2 (System)
│   ├── PhoneBatteryMonitor   this phone
│   └── airpods/              Source 3: decoder, models, scanner, state
├── data/
│   ├── DeviceMerger          merges every source into one de-duplicated list
│   ├── DeviceRepository      single source of truth (StateFlow) for UI, widget, service
│   ├── ReadingRecorder       history logging, alerts, widget refresh
│   ├── ReminderCalculator    learned days-between-charges, time remaining
│   ├── DiagnosticsStore      which sources were tried and how they went
│   ├── db/                   Room: readings, devices, connection events, charge events
│   └── settings/             DataStore preferences
├── service/                  BatteryMonitor engine, foreground service, boot receiver
├── notifications/            channels, alerts, case popup, reminders
├── work/                     WorkManager: snapshots + pruning, charge reminders
├── widget/                   Jetpack Glance widget
└── ui/                       Compose screens + ViewModels (StateFlow), theme, components
```

The monitoring engine runs whenever someone holds it: the foreground service (background) and/or the open app (low‑latency scanning). The history chart is drawn with Compose Canvas (a lightweight alternative to Vico that matches the glowing ring style and avoids an extra dependency).

## Troubleshooting

* **“This version of the Android Gradle plugin is not supported”** — update Android Studio to the latest stable release.
* **Nothing updates in the background** — exclude Juice from battery optimization (Settings ▸ Battery optimization ▸ Exclude Juice). On Samsung you can also add Juice to *Settings ▸ Battery ▸ Background usage limits ▸ Never sleeping apps*.
* **AirPods not detected** — open the case next to the phone; check Diagnostics ▸ AirPods scanning for the last signal strength and lower the signal threshold slightly if needed.
* **Is my Fit3 sharing its battery?** — connect it, wait a minute, then open Diagnostics; the card at the top answers exactly that.
