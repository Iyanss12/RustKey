@echo off
setlocal
set "CSC=C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not exist "%CSC%" (
    echo [ERROR] csc.exe tidak ditemukan di %CSC%
    exit /b 1
)
"%CSC%" /nologo /optimize+ /target:winexe /out:"F:\RustKey\rustkey-server.exe" /r:System.Windows.Forms.dll /r:System.Drawing.dll "F:\RustKey\src\server.cs" "F:\RustKey\src\QrEncoder.cs" "F:\RustKey\src\PairingStore.cs" "F:\RustKey\src\PairDialog.cs"
if errorlevel 1 (
    echo [ERROR] Kompilasi gagal.
    exit /b 1
)
echo [OK] F:\RustKey\rustkey-server.exe berhasil dibangun.
endlocal
