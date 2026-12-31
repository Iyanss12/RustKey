# Contributing to RustKey 60%

Thank you for your interest in contributing to **RustKey 60%**!

## Architecture Guidelines
- **Keep Transports Decoupled:** Android transport implementations (`BluetoothHidTransport`, `WebSocketTransport`) should conform to `InputTransport` so `KeyboardView` remains clean and independent.
- **Zero Heavy Dependencies:** Keep the PC tray server (`src/*.cs`) compilable directly with `.NET Framework csc.exe` and the Android client dependency-free.
- **Never Commit Secrets:** Do not commit `rustkey.token`, `trusted_devices.json`, or private signing keystores (`*.keystore`, `*.jks`).

## Pull Request Workflow
1. **Fork** the repository and create a branch from `main` (e.g. `git checkout -b fix/hid-reconnect`).
2. Verify the PC tray server builds cleanly:
   ```cmd
   C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /optimize+ /target:winexe /out:rustkey-server.exe /r:System.Windows.Forms.dll /r:System.Drawing.dll src\server.cs src\QrEncoder.cs src\PairingStore.cs src\PairDialog.cs
   ```
3. Open a **Pull Request** to `main` describing the fix or enhancement.

## Reporting Issues
Include your Windows/Android version, connection mode (`BT`, `WI-FI`, or `USB`), and steps to reproduce.
