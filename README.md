# RustKey 60%

[![Release](https://img.shields.io/github/v/release/Iyanss12/RustKey?include_prereleases&label=Release&color=2ea44f)](https://github.com/Iyanss12/RustKey/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Windows%20%2B%20Android-0078D6.svg)](https://github.com/Iyanss12/RustKey/releases)
[![Modes](https://img.shields.io/badge/Modes-BT%20%7C%20Wi--Fi%20%7C%20USB-orange.svg)](#features)

Lightweight 60% mechanical wireless keyboard for Windows PC controlled from an Android phone.

> **Download Ready-to-Use Binaries:** Grab `rustkey-server.exe` and `RustKey60.apk` directly from [**Releases (Latest)**](https://github.com/Iyanss12/RustKey/releases/latest).

Supports **3 switchable connection modes (`v1.2-beta`)**:
1. **`BT` — Bluetooth HID Native** — turns your Android phone into a real Bluetooth HID 60% keyboard with **zero PC software required** (paired devices only).
2. **`WI-FI` — Local Wi-Fi / Hotspot WebSocket** — connects to the lightweight Windows Tray Server (`port 8765`) after 1-time pairing (QR Code or 6-digit PIN).
3. **`USB` — ADB Reverse WebSocket** — ultra-low-latency wired mode via `127.0.0.1:8765` (`adb reverse tcp:8765 tcp:8765`).

*(Wi-Fi Direct is planned for a future release.)*

---

## Features

### Android Native App (`RustKey60.apk` — `v1.2-beta`)
- **Decoupled Transport Layer:** `InputTransport` interface with `BluetoothHidTransport`, `WebSocketTransport` (`WI-FI` / `USB`), and `TransportRouter` — `KeyboardView` stays untouched.
- **Compact Status Pill Switcher:** Switch seamlessly via `[ BT ] • [ WI-FI ] • [ USB ]` in the top status bar.
- **1-Time Pairing (QR + 6-Digit PIN Fallback):**
  - Scan QR (`rustkey://<IP>:<PORT>/<TOKEN>`) via lightweight scanner intent (or paste payload).
  - Manual fallback with `IP:PORT` + **6-digit PIN** for blurry cameras or devices without a QR scanner app.
- **Auto-Reconnect:** Saves `device_id`, per-device `token`, and `IP:PORT` in `SharedPreferences` so returning devices reconnect automatically.
- **Full-Screen Landscape 60% Layout:** Multi-touch Canvas keyboard with full Shift symbols, sticky `Shift` / `Ctrl` / `Alt`, `Fn` layer (`F1–F12`, arrows, navigation), and haptic feedback.

### PC Tray Server (`rustkey-server.exe` — C# .NET Framework)
- Active server implementation: **`src/server.cs`** + modular helpers (`QrEncoder.cs`, `PairingStore.cs`, `PairDialog.cs`).
  - *(Note: `src/main.rs`, `input.rs`, `ws.rs`, and `build.cmd` are kept as reference Rust source; building MSVC Rust currently requires Windows Kits `user32.lib`.)*
- System tray right-click menu:
  - **Pair Device (QR & PIN)** — opens a compact dialog showing a pure-C# generated QR Code, IP selector, `IP:PORT`, **6-digit PIN**, trusted device count, and Reset option.
  - **Buka Keyboard di HP (ADB)** — forwards port `8765` and opens browser fallback.
  - **Salin Link Wi-Fi** — copies local Wi-Fi web keyboard URL.
- **Trusted Devices Persistence:** Stores paired devices (`device_id` + per-device `token`) in `trusted_devices.json` (excluded from Git via `.gitignore`).
- **Port Notice:** Default port is **`8765`**. Avoid running `tarot_rust` simultaneously if it also binds port `8765`.

---

## Project Structure

```text
RustKey/
├── android/
│   ├── AndroidManifest.xml
│   ├── src/com/rustkey/hid/
│   │   ├── InputTransport.java       # Transport abstraction
│   │   ├── BluetoothHidTransport.java# Bluetooth HID wrapper
│   │   ├── WebSocketTransport.java   # Pure Java RFC 6455 WS client + /pair helper
│   │   ├── TransportRouter.java      # Active mode router (BT / WI-FI / USB)
│   │   ├── PairDialogHelper.java     # QR scan / paste / IP:PORT + 6-digit PIN UI
│   │   ├── HidKeyboard.java          # Native Bluetooth HID engine
│   │   ├── KeyboardView.java         # 60% landscape multi-touch Canvas UI
│   │   └── MainActivity.java         # Pill switcher, status bar, lifecycle
│   └── RustKey60.apk                 # Pre-built signed APK
├── src/
│   ├── server.cs                     # Active PC Tray Server (C# WinForms)
│   ├── QrEncoder.cs                  # Pure C# QR Code generator (ECC-L V1–V5)
│   ├── PairingStore.cs               # Master token, 6-digit PIN, trusted_devices.json
│   ├── PairDialog.cs                 # Tray "Pair Device" QR & PIN window
│   ├── ui.html                       # Browser fallback 60% keyboard UI
│   ├── main.rs / input.rs / ws.rs    # Legacy/reference Rust server source
├── build-pc.cmd                      # Builds rustkey-server.exe via csc.exe
├── build.cmd                         # Rust build script (requires Windows Kits)
├── .gitignore
└── README.md
```

---

## Build & Install

### 1. PC Tray Server (`rustkey-server.exe`)
```cmd
F:\RustKey\build-pc.cmd
```
Then launch `F:\RustKey\rustkey-server.exe`.

### 2. Android APK (`RustKey60.apk`)
Requires JDK 11+, Android SDK (`F:\tools\android-sdk`, `platforms;android-33`, `build-tools;34.0.0`), and ADB.
```powershell
$jdk  = "C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot\bin"
$sdk  = "F:\tools\android-sdk"
$bt   = "$sdk\build-tools\34.0.0"
$jar  = "$sdk\platforms\android-33\android.jar"
$proj = "F:\RustKey\android"
$tmp  = "$proj\build_tmp"

New-Item -ItemType Directory -Force -Path "$tmp\obj","$tmp\dex" | Out-Null
$srcs = Get-ChildItem "$proj\src" -Recurse -Filter "*.java" | ForEach-Object { $_.FullName }
& "$jdk\javac.exe" -source 11 -target 11 -cp $jar -d "$tmp\obj" $srcs
$classes = Get-ChildItem "$tmp\obj" -Recurse -Filter "*.class" | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --lib $jar --output "$tmp\dex" $classes
& "$bt\aapt2.exe" link -o "$tmp\unsigned.apk" -I $jar --manifest "$proj\AndroidManifest.xml" --auto-add-overlay
Push-Location "$tmp\dex"; & "$jdk\jar.exe" uf "$tmp\unsigned.apk" classes.dex; Pop-Location
& "$bt\zipalign.exe" -f -p 4 "$tmp\unsigned.apk" "$tmp\aligned.apk"
& "$bt\apksigner.bat" sign --ks "$proj\rustkey-debug.keystore" --out "$proj\RustKey60.apk" "$tmp\aligned.apk"

adb install -r "$proj\RustKey60.apk"
adb reverse tcp:8765 tcp:8765
adb shell am start -n com.rustkey.hid/.MainActivity
```

---

## Pairing Guide

### New Device (`WI-FI` / `USB`)
1. Right-click the **RustKey PC** tray icon → **Pair Device (QR & PIN)**.
2. On Android, tap **`WI-FI`** (or **`USB`** after running `adb reverse tcp:8765 tcp:8765`) → tap **Pair**.
3. Choose **Scan QR Code** (or **Tempel Payload**) **or** **Input Manual** (`IP:PORT` + **PIN 6 digit**).
4. Once paired, the PC saves the device in `trusted_devices.json` and the phone auto-connects immediately.

### Returning Device
- Just open **RustKey 60%** and tap **`WI-FI`** or **`USB`** — it reconnects automatically using the saved `device_id` and per-device `token` (no QR/PIN needed).

### Bluetooth (`BT`)
- Pair PC once in Windows Bluetooth Settings while RustKey 60% is open, then tap **`Pilih PC`** on Android.

---

## Troubleshooting
- **Wi-Fi cannot reach PC (`port 8765`):** Allow `rustkey-server.exe` (TCP port `8765`) in Windows Firewall for Private networks, and confirm the selected IP in **Pair Device** matches the Wi-Fi/Hotspot subnet.
- **`HID sibuk` in `BT` mode:** Toggle Android Bluetooth OFF → ON, then reopen RustKey 60%.
- **Port conflict:** Do not run `tarot_rust` at the same time on port `8765`.

---

## Documentation
- [Contributing Guide](CONTRIBUTING.md)
- [Security Policy](SECURITY.md)
- [Changelog](CHANGELOG.md)
- [MIT License](LICENSE)
