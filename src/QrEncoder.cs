using System;
using System.Collections.Generic;
using System.Drawing;
using System.Text;

/// <summary>
/// Pure C# ISO/IEC 18004 QR Code encoder (Byte mode, ECC Level L, Versions 1-5).
/// Zero external dependencies. Supports payloads up to 106 UTF-8 bytes.
/// </summary>
static class QrEncoder {
    private static readonly int[] GF_EXP = new int[512];
    private static readonly int[] GF_LOG = new int[256];

    // Single-block ECC-L tables for Versions 1..5
    private static readonly int[] DATA_CODEWORDS = { 0, 19, 34, 55, 80, 108 };
    private static readonly int[] EC_CODEWORDS   = { 0, 7, 10, 15, 20, 26 };
    private static readonly int[] ALIGN_POS      = { 0, 0, 18, 22, 26, 30 };

    // Format info for ECC Level L (01) + Mask 0 (000) -> BCH + XOR 0x5412 = 0x77C4
    private const int FORMAT_INFO_L_M0 = 0x77C4;

    static QrEncoder() {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
    }

    private static int GfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static byte[] PolyMul(byte[] p, byte[] q) {
        byte[] r = new byte[p.Length + q.Length - 1];
        for (int i = 0; i < p.Length; i++) {
            for (int j = 0; j < q.Length; j++) {
                r[i + j] ^= (byte)GfMul(p[i], q[j]);
            }
        }
        return r;
    }

    private static byte[] RsGeneratorPoly(int degree) {
        byte[] poly = { 1 };
        for (int i = 0; i < degree; i++) {
            poly = PolyMul(poly, new byte[] { 1, (byte)GF_EXP[i] });
        }
        return poly;
    }

    private static byte[] RsComputeEc(byte[] data, int ecCount) {
        byte[] gen = RsGeneratorPoly(ecCount);
        byte[] buf = new byte[data.Length + ecCount];
        Array.Copy(data, 0, buf, 0, data.Length);
        for (int i = 0; i < data.Length; i++) {
            byte coef = buf[i];
            if (coef != 0) {
                for (int j = 1; j < gen.Length; j++) {
                    buf[i + j] ^= (byte)GfMul(gen[j], coef);
                }
            }
        }
        byte[] ec = new byte[ecCount];
        Array.Copy(buf, data.Length, ec, 0, ecCount);
        return ec;
    }

    private static int PickVersion(int byteLen) {
        // Byte mode overhead: 4-bit mode + 8-bit length + 4-bit terminator = 16 bits (2 bytes)
        for (int v = 1; v <= 5; v++) {
            if (byteLen + 2 <= DATA_CODEWORDS[v]) return v;
        }
        throw new ArgumentException("QR payload terlalu panjang (maks 106 byte).");
    }

    private static byte[] BuildCodewords(byte[] payload, int version) {
        int dataCap = DATA_CODEWORDS[version];
        List<bool> bits = new List<bool>(dataCap * 8);

        // Mode indicator: Byte = 0100
        AppendBits(bits, 0x4, 4);
        // Character count indicator: 8 bits for Versions 1-9
        AppendBits(bits, payload.Length, 8);
        // Data bytes
        foreach (byte b in payload) AppendBits(bits, b, 8);

        // Terminator (up to 4 zero bits)
        int termLen = Math.Min(4, dataCap * 8 - bits.Count);
        AppendBits(bits, 0, termLen);

        // Pad to byte boundary
        while (bits.Count % 8 != 0) bits.Add(false);

        byte[] data = new byte[dataCap];
        int byteCount = bits.Count / 8;
        for (int i = 0; i < byteCount; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | (bits[i * 8 + b] ? 1 : 0);
            }
            data[i] = (byte)val;
        }

        // Pad codewords alternating 0xEC, 0x11
        bool flip = false;
        for (int i = byteCount; i < dataCap; i++) {
            data[i] = flip ? (byte)0x11 : (byte)0xEC;
            flip = !flip;
        }

        byte[] ec = RsComputeEc(data, EC_CODEWORDS[version]);
        byte[] all = new byte[data.Length + ec.Length];
        Array.Copy(data, 0, all, 0, data.Length);
        Array.Copy(ec, 0, all, data.Length, ec.Length);
        return all;
    }

    private static void AppendBits(List<bool> bits, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            bits.Add(((val >> i) & 1) != 0);
        }
    }

    private static void SetFunction(bool[,] modules, bool[,] isFunc, int r, int c, bool dark) {
        int n = modules.GetLength(0);
        if (r < 0 || c < 0 || r >= n || c >= n) return;
        modules[r, c] = dark;
        isFunc[r, c] = true;
    }

    private static void DrawFinder(bool[,] modules, bool[,] isFunc, int top, int left) {
        for (int dr = -1; dr <= 7; dr++) {
            for (int dc = -1; dc <= 7; dc++) {
                int r = top + dr, c = left + dc;
                bool inOuter = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
                bool dark = inOuter && (
                    dr == 0 || dr == 6 || dc == 0 || dc == 6 ||
                    (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4)
                );
                SetFunction(modules, isFunc, r, c, dark);
            }
        }
    }

    private static void DrawAlignment(bool[,] modules, bool[,] isFunc, int cr, int cc) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                bool dark = Math.Max(Math.Abs(dr), Math.Abs(dc)) != 1;
                SetFunction(modules, isFunc, cr + dr, cc + dc, dark);
            }
        }
    }

    private static void DrawFormatBits(bool[,] modules, bool[,] isFunc, int n) {
        // Reserve & write format info around top-left, bottom-left, top-right
        // Bit 14 (MSB) to bit 0 (LSB)
        for (int i = 0; i <= 5; i++) SetFunction(modules, isFunc, 8, i, ((FORMAT_INFO_L_M0 >> (14 - i)) & 1) != 0);
        SetFunction(modules, isFunc, 8, 7, ((FORMAT_INFO_L_M0 >> (14 - 6)) & 1) != 0);
        SetFunction(modules, isFunc, 8, 8, ((FORMAT_INFO_L_M0 >> (14 - 7)) & 1) != 0);
        SetFunction(modules, isFunc, 7, 8, ((FORMAT_INFO_L_M0 >> (14 - 8)) & 1) != 0);
        for (int i = 9; i < 15; i++) SetFunction(modules, isFunc, 14 - i, 8, ((FORMAT_INFO_L_M0 >> (14 - i)) & 1) != 0);

        for (int i = 0; i <= 6; i++) SetFunction(modules, isFunc, n - 1 - i, 8, ((FORMAT_INFO_L_M0 >> (14 - i)) & 1) != 0);
        for (int i = 7; i < 15; i++) SetFunction(modules, isFunc, 8, n - 15 + i, ((FORMAT_INFO_L_M0 >> (14 - i)) & 1) != 0);
    }

    public static bool[,] EncodeMatrix(string text) {
        byte[] payload = Encoding.UTF8.GetBytes(text);
        int version = PickVersion(payload.Length);
        int n = 17 + version * 4;
        bool[,] modules = new bool[n, n];
        bool[,] isFunc = new bool[n, n];

        DrawFinder(modules, isFunc, 0, 0);
        DrawFinder(modules, isFunc, 0, n - 7);
        DrawFinder(modules, isFunc, n - 7, 0);

        for (int i = 8; i < n - 8; i++) {
            bool dark = (i % 2) == 0;
            if (!isFunc[6, i]) SetFunction(modules, isFunc, 6, i, dark);
            if (!isFunc[i, 6]) SetFunction(modules, isFunc, i, 6, dark);
        }

        if (version >= 2) {
            int ap = ALIGN_POS[version];
            DrawAlignment(modules, isFunc, ap, ap);
        }

        // Dark module
        SetFunction(modules, isFunc, 4 * version + 9, 8, true);

        // Format info (ECC L + Mask 0)
        DrawFormatBits(modules, isFunc, n);

        // Place data bits in zigzag column pairs from right to left
        byte[] codewords = BuildCodewords(payload, version);
        int bitIdx = 0;
        int totalBits = codewords.Length * 8;
        bool upward = true;
        for (int right = n - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5; // skip vertical timing column
            for (int step = 0; step < n; step++) {
                int r = upward ? (n - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int c = right - j;
                    if (isFunc[r, c]) continue;
                    bool bit = false;
                    if (bitIdx < totalBits) {
                        bit = ((codewords[bitIdx >> 3] >> (7 - (bitIdx & 7))) & 1) != 0;
                        bitIdx++;
                    }
                    // Mask 0: invert when (r + c) % 2 == 0
                    if (((r + c) & 1) == 0) bit = !bit;
                    modules[r, c] = bit;
                }
            }
            upward = !upward;
        }
        return modules;
    }

    public static Bitmap RenderBitmap(string text, int scale, int quietModules) {
        bool[,] mat = EncodeMatrix(text);
        int n = mat.GetLength(0);
        int dim = (n + quietModules * 2) * scale;
        Bitmap bmp = new Bitmap(dim, dim);
        using (Graphics g = Graphics.FromImage(bmp)) {
            g.Clear(Color.White);
            using (Brush black = new SolidBrush(Color.Black)) {
                for (int r = 0; r < n; r++) {
                    for (int c = 0; c < n; c++) {
                        if (mat[r, c]) {
                            g.FillRectangle(black, (c + quietModules) * scale, (r + quietModules) * scale, scale, scale);
                        }
                    }
                }
            }
        }
        return bmp;
    }
}
