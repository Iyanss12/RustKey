using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;

sealed class TrustedDevice {
    public string DeviceId;
    public string Name;
    public string Token;
    public string PairedAt;
}

/// <summary>
/// Manages master token (rustkey.token), derived 6-digit pairing PIN, and trusted_devices.json.
/// </summary>
sealed class PairingStore {
    private readonly object sync = new object();
    private readonly string tokenPath;
    private readonly string devicesPath;
    private readonly List<TrustedDevice> devices = new List<TrustedDevice>();

    public string MasterToken { get; private set; }
    public string PairingPin { get; private set; }

    public PairingStore(string baseDir) {
        tokenPath = Path.Combine(baseDir, "rustkey.token");
        devicesPath = Path.Combine(baseDir, "trusted_devices.json");
        LoadOrCreateMasterToken();
        PairingPin = DerivePin(MasterToken);
        LoadDevices();
    }

    private void LoadOrCreateMasterToken() {
        string tok = null;
        try {
            if (File.Exists(tokenPath)) tok = File.ReadAllText(tokenPath).Trim();
        } catch {}
        if (string.IsNullOrEmpty(tok) || tok.Length < 16) {
            tok = GenerateTokenHex(16);
            File.WriteAllText(tokenPath, tok, Encoding.UTF8);
        }
        MasterToken = tok;
    }

    private static string GenerateTokenHex(int byteLen) {
        byte[] rb = new byte[byteLen];
        using (var rng = RandomNumberGenerator.Create()) rng.GetBytes(rb);
        return BitConverter.ToString(rb).Replace("-", "").ToLowerInvariant();
    }

    public static string DerivePin(string masterToken) {
        using (var sha = SHA256.Create()) {
            byte[] hash = sha.ComputeHash(Encoding.UTF8.GetBytes("rustkey-pin:" + masterToken));
            uint num = BitConverter.ToUInt32(hash, 0) % 1000000u;
            return num.ToString("D6");
        }
    }

    private static bool FixedEquals(string a, string b) {
        if (a == null || b == null) return false;
        if (a.Length != b.Length) return false;
        int diff = 0;
        for (int i = 0; i < a.Length; i++) diff |= a[i] ^ b[i];
        return diff == 0;
    }

    public bool ValidatePin(string pin) {
        if (string.IsNullOrEmpty(pin)) return false;
        string clean = pin.Replace(" ", "").Replace("-", "").Trim();
        return FixedEquals(clean, PairingPin);
    }

    public bool ValidateMasterToken(string tok) {
        if (string.IsNullOrEmpty(tok)) return false;
        return FixedEquals(tok.Trim(), MasterToken);
    }

    public TrustedDevice PairDevice(string deviceId, string name) {
        if (string.IsNullOrEmpty(deviceId)) throw new ArgumentException("device_id kosong");
        string cleanId = deviceId.Trim();
        string cleanName = string.IsNullOrEmpty(name) ? "Android Device" : name.Trim();
        if (cleanId.Length > 80) cleanId = cleanId.Substring(0, 80);
        if (cleanName.Length > 60) cleanName = cleanName.Substring(0, 60);

        lock (sync) {
            TrustedDevice existing = null;
            for (int i = 0; i < devices.Count; i++) {
                if (string.Equals(devices[i].DeviceId, cleanId, StringComparison.OrdinalIgnoreCase)) {
                    existing = devices[i];
                    break;
                }
            }
            if (existing == null) {
                existing = new TrustedDevice { DeviceId = cleanId };
                devices.Add(existing);
            }
            existing.Name = cleanName;
            existing.Token = GenerateTokenHex(16);
            existing.PairedAt = DateTime.UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ");
            SaveDevicesLocked();
            return existing;
        }
    }

    public bool IsAuthorized(string deviceId, string tok) {
        if (string.IsNullOrEmpty(tok)) return false;
        string cleanTok = tok.Trim();
        if (FixedEquals(cleanTok, MasterToken)) return true;

        if (string.IsNullOrEmpty(deviceId)) return false;
        string cleanId = deviceId.Trim();
        lock (sync) {
            for (int i = 0; i < devices.Count; i++) {
                TrustedDevice d = devices[i];
                if (string.Equals(d.DeviceId, cleanId, StringComparison.OrdinalIgnoreCase) &&
                    FixedEquals(d.Token, cleanTok)) {
                    return true;
                }
            }
        }
        return false;
    }

    public int TrustedCount() {
        lock (sync) return devices.Count;
    }

    public void ClearAllDevices() {
        lock (sync) {
            devices.Clear();
            SaveDevicesLocked();
        }
    }

    public static string JsonEscape(string s) {
        if (s == null) return "";
        var sb = new StringBuilder(s.Length + 8);
        foreach (char c in s) {
            switch (c) {
                case '\\': sb.Append("\\\\"); break;
                case '"': sb.Append("\\\""); break;
                case '\r': sb.Append("\\r"); break;
                case '\n': sb.Append("\\n"); break;
                case '\t': sb.Append("\\t"); break;
                default:
                    if (c < 32) sb.Append("\\u").Append(((int)c).ToString("x4"));
                    else sb.Append(c);
                    break;
            }
        }
        return sb.ToString();
    }

    private static string JsonUnescape(string s) {
        if (string.IsNullOrEmpty(s)) return "";
        var sb = new StringBuilder(s.Length);
        for (int i = 0; i < s.Length; i++) {
            char c = s[i];
            if (c == '\\' && i + 1 < s.Length) {
                char n = s[++i];
                switch (n) {
                    case '\\': sb.Append('\\'); break;
                    case '"': sb.Append('"'); break;
                    case 'r': sb.Append('\r'); break;
                    case 'n': sb.Append('\n'); break;
                    case 't': sb.Append('\t'); break;
                    case 'u':
                        if (i + 4 < s.Length) {
                            int code;
                            if (int.TryParse(s.Substring(i + 1, 4), System.Globalization.NumberStyles.HexNumber, null, out code)) {
                                sb.Append((char)code);
                                i += 4;
                            }
                        }
                        break;
                    default: sb.Append(n); break;
                }
            } else {
                sb.Append(c);
            }
        }
        return sb.ToString();
    }

    private void SaveDevicesLocked() {
        var sb = new StringBuilder();
        sb.Append("{\r\n  \"devices\": [\r\n");
        for (int i = 0; i < devices.Count; i++) {
            var d = devices[i];
            sb.Append("    { ");
            sb.Append("\"device_id\": \"").Append(JsonEscape(d.DeviceId)).Append("\", ");
            sb.Append("\"name\": \"").Append(JsonEscape(d.Name)).Append("\", ");
            sb.Append("\"token\": \"").Append(JsonEscape(d.Token)).Append("\", ");
            sb.Append("\"paired_at\": \"").Append(JsonEscape(d.PairedAt)).Append("\" }");
            if (i < devices.Count - 1) sb.Append(",");
            sb.Append("\r\n");
        }
        sb.Append("  ]\r\n}\r\n");
        File.WriteAllText(devicesPath, sb.ToString(), Encoding.UTF8);
    }

    private void LoadDevices() {
        lock (sync) {
            devices.Clear();
            if (!File.Exists(devicesPath)) return;
            try {
                string raw = File.ReadAllText(devicesPath, Encoding.UTF8);
                MatchCollection objs = Regex.Matches(raw, @"\{[^{}]*\}");
                foreach (Match m in objs) {
                    string obj = m.Value;
                    string id = ExtractField(obj, "device_id");
                    string tok = ExtractField(obj, "token");
                    if (string.IsNullOrEmpty(id) || string.IsNullOrEmpty(tok)) continue;
                    devices.Add(new TrustedDevice {
                        DeviceId = id,
                        Name = ExtractField(obj, "name"),
                        Token = tok,
                        PairedAt = ExtractField(obj, "paired_at")
                    });
                }
            } catch {}
        }
    }

    private static string ExtractField(string obj, string key) {
        var m = Regex.Match(obj, "\"" + Regex.Escape(key) + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"");
        return m.Success ? JsonUnescape(m.Groups[1].Value) : "";
    }
}
