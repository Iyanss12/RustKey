# Changelog

All notable changes to **RustKey 60%** are documented in this file.

## [v1.2-beta] - 2026-12-29
### Added
- Decoupled `InputTransport` layer on Android (`BluetoothHidTransport`, `WebSocketTransport`, `TransportRouter`) with `[ BT ] • [ WI-FI ] • [ USB ]` pill switcher.
- One-time pairing via pure-C# QR Code (`rustkey://<IP>:<PORT>/<TOKEN>`) and 6-digit PIN fallback, with `trusted_devices.json` persistence and auto-reconnect.
- Windows Tray Server (`rustkey-server.exe` in C# .NET Framework, port `8765`) with `Pair Device (QR & PIN)`, ADB reverse helper, and Wi-Fi link copy.
- Signed `RustKey60.apk` and `rustkey-server.exe` published on GitHub Releases.
