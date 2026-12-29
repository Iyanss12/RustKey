using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Windows.Forms;

class RustKeyServer {
    [StructLayout(LayoutKind.Sequential)]
    struct KEYBDINPUT { public ushort wVk; public ushort wScan; public uint dwFlags; public uint time; public IntPtr dwExtraInfo; }
    [StructLayout(LayoutKind.Sequential)]
    struct MOUSEINPUT { public int dx, dy; public uint mouseData, dwFlags, time; public IntPtr dwExtraInfo; }
    [StructLayout(LayoutKind.Explicit)]
    struct INPUTUNION { [FieldOffset(0)] public KEYBDINPUT ki; [FieldOffset(0)] public MOUSEINPUT mi; }
    [StructLayout(LayoutKind.Sequential)]
    struct INPUT { public uint type; public INPUTUNION u; }

    [DllImport("user32.dll")] static extern uint SendInput(uint n, INPUT[] p, int cb);
    [DllImport("user32.dll")] static extern uint MapVirtualKeyW(uint code, uint mapType);
    [DllImport("user32.dll")] static extern bool DestroyIcon(IntPtr hIcon);

    static readonly Dictionary<string, ushort> VK = new Dictionary<string, ushort> {
        {"ESC",0x1B},{"GRAVE",0xC0},{"1",0x31},{"2",0x32},{"3",0x33},{"4",0x34},{"5",0x35},
        {"6",0x36},{"7",0x37},{"8",0x38},{"9",0x39},{"0",0x30},{"MINUS",0xBD},{"EQUAL",0xBB},{"BKSP",0x08},
        {"TAB",0x09},{"Q",0x51},{"W",0x57},{"E",0x45},{"R",0x52},{"T",0x54},{"Y",0x59},{"U",0x55},
        {"I",0x49},{"O",0x4F},{"P",0x50},{"LBRACKET",0xDB},{"RBRACKET",0xDD},{"BSLASH",0xDC},
        {"CAPS",0x14},{"A",0x41},{"S",0x53},{"D",0x44},{"F",0x46},{"G",0x47},{"H",0x48},{"J",0x4A},
        {"K",0x4B},{"L",0x4C},{"SEMI",0xBA},{"QUOTE",0xDE},{"ENTER",0x0D},
        {"LSHIFT",0xA0},{"RSHIFT",0xA1},{"Z",0x5A},{"X",0x58},{"C",0x43},{"V",0x56},{"B",0x42},
        {"N",0x4E},{"M",0x4D},{"COMMA",0xBC},{"DOT",0xBE},{"SLASH",0xBF},
        {"LCTRL",0xA2},{"RCTRL",0xA3},{"LWIN",0x5B},{"LALT",0xA4},{"RALT",0xA5},{"SPACE",0x20},
        {"F1",0x70},{"F2",0x71},{"F3",0x72},{"F4",0x73},{"F5",0x74},{"F6",0x75},
        {"F7",0x76},{"F8",0x77},{"F9",0x78},{"F10",0x79},{"F11",0x7A},{"F12",0x7B},
        {"UP",0x26},{"DOWN",0x28},{"LEFT",0x25},{"RIGHT",0x27},{"DEL",0x2E},{"INS",0x2D},
        {"HOME",0x24},{"END",0x23},{"PGUP",0x21},{"PGDN",0x22},{"PRTSC",0x2C},
        {"VOL_UP",0xAF},{"VOL_DOWN",0xAE},{"VOL_MUTE",0xAD}
    };

    static bool IsExt(ushort vk) {
        return (vk >= 0x21 && vk <= 0x28) || vk == 0x2D || vk == 0x2E || vk == 0x2C
            || vk == 0x5B || vk == 0x5C || vk == 0x5D || vk == 0xA3 || vk == 0xA5;
    }

    static void SendVk(ushort vk, bool down) {
        uint flags = IsExt(vk) ? 1u : 0u;
        if (!down) flags |= 2u;
        var inp = new INPUT[1];
        inp[0].type = 1;
        inp[0].u.ki = new KEYBDINPUT { wVk = vk, wScan = (ushort)MapVirtualKeyW(vk, 0), dwFlags = flags };
        SendInput(1, inp, Marshal.SizeOf(typeof(INPUT)));
    }

    static void ReleaseMods() {
        foreach (ushort vk in new ushort[] { 0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0x5B, 0x5C }) SendVk(vk, false);
    }

    static string baseDir;
    static PairingStore store;
    static int serverPort = 8765;
    static int activeClients = 0;
    static volatile bool running = true;
    static TcpListener listener;
    static NotifyIcon trayIcon;
    static ToolStripMenuItem statusItem;
    static Form uiSyncForm;
    static Icon iconIdle;
    static Icon iconConnected;

    const string MANIFEST = "{\"name\":\"RustKey 60%\",\"short_name\":\"RustKey\",\"display\":\"fullscreen\",\"orientation\":\"landscape\",\"background_color\":\"#0b0d14\",\"theme_color\":\"#0b0d14\",\"start_url\":\"/\"}";

    static Icon MakeTrayIcon(Color dotColor) {
        using (var bmp = new Bitmap(32, 32))
        using (var g = Graphics.FromImage(bmp)) {
            g.Clear(Color.Transparent);
            using (var bg = new SolidBrush(Color.FromArgb(24, 30, 48)))
            using (var border = new Pen(Color.FromArgb(90, 120, 210), 2)) {
                g.FillRectangle(bg, 2, 6, 28, 20);
                g.DrawRectangle(border, 2, 6, 28, 20);
            }
            using (var keyBr = new SolidBrush(Color.FromArgb(220, 230, 255))) {
                for (int r = 0; r < 2; r++)
                    for (int c = 0; c < 4; c++)
                        g.FillRectangle(keyBr, 6 + c * 5, 10 + r * 5, 3, 3);
                g.FillRectangle(keyBr, 8, 20, 16, 3);
            }
            using (var dot = new SolidBrush(dotColor))
                g.FillEllipse(dot, 21, 1, 10, 10);
            IntPtr hIcon = bmp.GetHicon();
            Icon cloned = (Icon)Icon.FromHandle(hIcon).Clone();
            DestroyIcon(hIcon);
            return cloned;
        }
    }

    static List<string> GetLocalIps() {
        var ranked = new List<Tuple<int, string>>();
        try {
            foreach (var ni in NetworkInterface.GetAllNetworkInterfaces()) {
                if (ni.OperationalStatus != OperationalStatus.Up) continue;
                if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback ||
                    ni.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;
                var props = ni.GetIPProperties();
                bool hasGw = props.GatewayAddresses != null && props.GatewayAddresses.Count > 0;
                bool isWifi = ni.NetworkInterfaceType == NetworkInterfaceType.Wireless80211;
                foreach (var ua in props.UnicastAddresses) {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork) continue;
                    string s = ua.Address.ToString();
                    if (s.StartsWith("127.") || s.StartsWith("169.254.")) continue;
                    int score = (hasGw ? 10 : 0) + (isWifi ? 5 : 0) + (s.StartsWith("192.168.") ? 2 : (s.StartsWith("10.") ? 1 : 0));
                    bool exists = false;
                    foreach (var item in ranked) if (item.Item2 == s) { exists = true; break; }
                    if (!exists) ranked.Add(Tuple.Create(score, s));
                }
            }
        } catch {}
        ranked.Sort((a, b) => b.Item1.CompareTo(a.Item1));
        var result = new List<string>();
        foreach (var item in ranked) result.Add(item.Item2);
        if (result.Count == 0) result.Add("127.0.0.1");
        return result;
    }

    static string GetLocalIp() {
        return GetLocalIps()[0];
    }

    static void UpdateTray() {
        if (uiSyncForm == null || uiSyncForm.IsDisposed || !uiSyncForm.IsHandleCreated) return;
        try {
            uiSyncForm.BeginInvoke((Action)(() => {
                int c = Interlocked.CompareExchange(ref activeClients, 0, 0);
                string state = c > 0 ? ("Terhubung (" + c + " HP)") : "Menunggu HP...";
                trayIcon.Icon = c > 0 ? iconConnected : iconIdle;
                trayIcon.Text = "RustKey 60% • " + state;
                if (statusItem != null) statusItem.Text = "Status: " + state + " (Port " + serverPort + ")";
            }));
        } catch {}
    }

    static string GetParam(string path, string key) {
        int q = path.IndexOf('?');
        if (q < 0) return null;
        foreach (var pair in path.Substring(q + 1).Split('&')) {
            var kv = pair.Split(new[] { '=' }, 2);
            if (kv.Length == 2 && kv[0] == key) return Uri.UnescapeDataString(kv[1]);
        }
        return null;
    }

    static bool ReadExact(NetworkStream ns, byte[] buf, int count) {
        int off = 0;
        while (off < count) {
            int r = ns.Read(buf, off, count - off);
            if (r <= 0) return false;
            off += r;
        }
        return true;
    }

    static void WriteJson(NetworkStream ns, string statusLine, string json) {
        var b = Encoding.UTF8.GetBytes(json);
        var h = Encoding.UTF8.GetBytes("HTTP/1.1 " + statusLine + "\r\nContent-Type: application/json; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: " + b.Length + "\r\nConnection: close\r\n\r\n");
        ns.Write(h, 0, h.Length);
        ns.Write(b, 0, b.Length);
    }

    static string GetBodyParam(string body, string key) {
        if (string.IsNullOrEmpty(body)) return null;
        foreach (var pair in body.Trim().Split('&')) {
            var kv = pair.Split(new[] { '=' }, 2);
            if (kv.Length == 2 && kv[0] == key) return Uri.UnescapeDataString(kv[1].Replace("+", " "));
        }
        return null;
    }

    static void HandleClient(TcpClient client) {
        using (client) {
            client.NoDelay = true;
            var ns = client.GetStream();
            var buf = new byte[4096];
            int n;
            try { n = ns.Read(buf, 0, buf.Length); } catch { return; }
            if (n <= 0) return;
            var req = Encoding.UTF8.GetString(buf, 0, n);
            int headerEnd = req.IndexOf("\r\n\r\n");
            string head = headerEnd >= 0 ? req.Substring(0, headerEnd) : req;
            string body = headerEnd >= 0 ? req.Substring(headerEnd + 4) : "";
            var lines = head.Split(new[] { "\r\n" }, StringSplitOptions.None);
            if (lines.Length == 0) return;
            var parts = lines[0].Split(' ');
            var path = parts.Length > 1 ? parts[1] : "/";

            string wsKey = null;
            foreach (var line in lines) {
                int idx = line.IndexOf(':');
                if (idx > 0 && line.Substring(0, idx).Trim().Equals("Sec-WebSocket-Key", StringComparison.OrdinalIgnoreCase))
                    wsKey = line.Substring(idx + 1).Trim();
            }

            if (path.StartsWith("/pair")) {
                string deviceId = GetParam(path, "device_id") ?? GetBodyParam(body, "device_id");
                string name = GetParam(path, "name") ?? GetBodyParam(body, "name");
                string pin = GetParam(path, "pin") ?? GetBodyParam(body, "pin");
                string tok = GetParam(path, "token") ?? GetBodyParam(body, "token");
                bool ok = !string.IsNullOrEmpty(deviceId) && (store.ValidatePin(pin) || store.ValidateMasterToken(tok));
                if (!ok) {
                    WriteJson(ns, "403 Forbidden", "{\"ok\":false,\"error\":\"PIN atau QR tidak valid\"}");
                    return;
                }
                var dev = store.PairDevice(deviceId, name);
                PairDialog.NotifyCountChanged();
                string json = "{\"ok\":true,\"token\":\"" + PairingStore.JsonEscape(dev.Token)
                    + "\",\"device_id\":\"" + PairingStore.JsonEscape(dev.DeviceId)
                    + "\",\"pc_name\":\"" + PairingStore.JsonEscape(Environment.MachineName) + "\"}";
                WriteJson(ns, "200 OK", json);
                return;
            }

            if (path.StartsWith("/ws")) {
                if (!store.IsAuthorized(GetParam(path, "device_id"), GetParam(path, "token")) || wsKey == null) {
                    var deny = Encoding.UTF8.GetBytes("HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\n\r\nForbidden");
                    ns.Write(deny, 0, deny.Length);
                    return;
                }
                string accept;
                using (var sha1 = SHA1.Create()) {
                    accept = Convert.ToBase64String(sha1.ComputeHash(Encoding.UTF8.GetBytes(wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")));
                }
                var hs = Encoding.UTF8.GetBytes("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n");
                ns.Write(hs, 0, hs.Length);
                Interlocked.Increment(ref activeClients);
                UpdateTray();
                var hdr = new byte[2];
                try {
                    while (running && ReadExact(ns, hdr, 2)) {
                        int op = hdr[0] & 0x0F;
                        bool masked = (hdr[1] & 0x80) != 0;
                        int len = hdr[1] & 0x7F;
                        if (len == 126) { var ext = new byte[2]; if (!ReadExact(ns, ext, 2)) break; len = (ext[0] << 8) | ext[1]; }
                        else if (len == 127) break;
                        var mask = new byte[4];
                        if (masked && !ReadExact(ns, mask, 4)) break;
                        var payload = new byte[len];
                        if (len > 0 && !ReadExact(ns, payload, len)) break;
                        if (masked) for (int i = 0; i < len; i++) payload[i] ^= mask[i % 4];
                        if (op == 8) break;
                        if (op == 9) { ns.Write(new byte[] { 0x8A, 0x00 }, 0, 2); continue; }
                        if (op == 1) {
                            var msg = Encoding.UTF8.GetString(payload);
                            if (msg == "REL") { ReleaseMods(); continue; }
                            int c = msg.IndexOf(':');
                            ushort vk;
                            if (c > 0 && VK.TryGetValue(msg.Substring(c + 1), out vk)) {
                                var act = msg.Substring(0, c);
                                if (act == "D") SendVk(vk, true);
                                else if (act == "U") SendVk(vk, false);
                                else if (act == "T") { SendVk(vk, true); SendVk(vk, false); }
                            }
                        }
                    }
                } catch {} finally {
                    ReleaseMods();
                    Interlocked.Decrement(ref activeClients);
                    UpdateTray();
                }
                return;
            }

            if (path.StartsWith("/health")) {
                var ok = Encoding.UTF8.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok");
                ns.Write(ok, 0, ok.Length);
                return;
            }
            if (path.StartsWith("/manifest.json")) {
                var b = Encoding.UTF8.GetBytes(MANIFEST);
                var h = Encoding.UTF8.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: application/manifest+json\r\nContent-Length: " + b.Length + "\r\nConnection: close\r\n\r\n");
                ns.Write(h, 0, h.Length); ns.Write(b, 0, b.Length);
                return;
            }
            if (!store.ValidateMasterToken(GetParam(path, "token"))) {
                var b = Encoding.UTF8.GetBytes("403 Forbidden - Perangkat tidak diotorisasi.");
                var h = Encoding.UTF8.GetBytes("HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: " + b.Length + "\r\nConnection: close\r\n\r\n");
                ns.Write(h, 0, h.Length); ns.Write(b, 0, b.Length);
                return;
            }
            string uiHtml = File.ReadAllText(Path.Combine(baseDir, "src", "ui.html"), Encoding.UTF8);
            var htmlBytes = Encoding.UTF8.GetBytes(uiHtml);
            var hdrBytes = Encoding.UTF8.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: " + htmlBytes.Length + "\r\nConnection: close\r\n\r\n");
            ns.Write(hdrBytes, 0, hdrBytes.Length); ns.Write(htmlBytes, 0, htmlBytes.Length);
        }
    }

    static void OpenOnPhoneAdb() {
        string adb = @"C:\Program Files (x86)\Minimal ADB and Fastboot\adb.exe";
        if (!File.Exists(adb)) adb = @"C:\adb\adb.exe";
        if (!File.Exists(adb)) return;
        try {
            var p1 = Process.Start(new ProcessStartInfo(adb, "reverse tcp:" + serverPort + " tcp:" + serverPort) { CreateNoWindow = true, UseShellExecute = false });
            if (p1 != null) p1.WaitForExit(3000);
            string url = "http://127.0.0.1:" + serverPort + "/?token=" + store.MasterToken;
            Process.Start(new ProcessStartInfo(adb, "shell am start -a android.intent.action.VIEW -d \"" + url + "\"") { CreateNoWindow = true, UseShellExecute = false });
        } catch {}
    }

    [STAThread]
    static void Main(string[] args) {
        bool createdNew;
        using (var mutex = new Mutex(true, "Local\\RustKeyPCServer", out createdNew)) {
            if (!createdNew) return;
            if (args.Length > 0) int.TryParse(args[0], out serverPort);
            baseDir = AppDomain.CurrentDomain.BaseDirectory;
            store = new PairingStore(baseDir);

            listener = new TcpListener(IPAddress.Any, serverPort);
            listener.Start();
            new Thread(() => {
                while (running) {
                    try {
                        var c = listener.AcceptTcpClient();
                        new Thread(() => HandleClient(c)) { IsBackground = true }.Start();
                    } catch { if (!running) break; }
                }
            }) { IsBackground = true }.Start();

            Application.EnableVisualStyles();
            iconIdle = MakeTrayIcon(Color.FromArgb(245, 158, 11));
            iconConnected = MakeTrayIcon(Color.FromArgb(34, 197, 94));

            uiSyncForm = new Form { ShowInTaskbar = false, WindowState = FormWindowState.Minimized, Opacity = 0 };
            var _ = uiSyncForm.Handle;

            var menu = new ContextMenuStrip();
            statusItem = new ToolStripMenuItem("Status: Menunggu HP... (Port " + serverPort + ")") { Enabled = false };
            menu.Items.Add(statusItem);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Pair Device (QR & PIN)", null, (s, e) => PairDialog.ShowSingleton(store, serverPort, GetLocalIps()));
            menu.Items.Add("Buka Keyboard di HP (ADB)", null, (s, e) => new Thread(OpenOnPhoneAdb) { IsBackground = true }.Start());
            menu.Items.Add("Salin Link Wi-Fi", null, (s, e) => {
                string url = "http://" + GetLocalIp() + ":" + serverPort + "/?token=" + store.MasterToken;
                Clipboard.SetText(url);
                trayIcon.ShowBalloonTip(2000, "RustKey 60%", "Link Wi-Fi disalin: " + GetLocalIp() + ":" + serverPort, ToolTipIcon.Info);
            });
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Keluar (Exit)", null, (s, e) => {
                running = false;
                try { listener.Stop(); } catch {}
                trayIcon.Visible = false;
                trayIcon.Dispose();
                Application.Exit();
            });

            trayIcon = new NotifyIcon {
                Icon = iconIdle,
                Text = "RustKey 60% • Menunggu HP...",
                ContextMenuStrip = menu,
                Visible = true
            };
            trayIcon.ShowBalloonTip(2500, "RustKey 60% Aktif", "Klik kanan ikon tray ini untuk pantau status atau Exit.", ToolTipIcon.Info);

            Application.Run();
        }
    }
}
