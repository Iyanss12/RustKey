using System;
using System.Collections.Generic;
using System.Drawing;
using System.Windows.Forms;

/// <summary>
/// Compact single-instance Windows dialog showing pairing QR Code, IP:PORT, and 6-digit PIN.
/// </summary>
sealed class PairDialog : Form {
    private static PairDialog activeInstance;

    private readonly PairingStore store;
    private readonly int port;
    private readonly ComboBox ipBox;
    private readonly PictureBox qrBox;
    private readonly Label ipPortLabel;
    private readonly Label pinLabel;
    private readonly Label countLabel;
    private string currentPayload = "";

    public static void ShowSingleton(PairingStore store, int port, List<string> ips) {
        if (activeInstance != null && !activeInstance.IsDisposed) {
            activeInstance.RefreshData(ips);
            activeInstance.Activate();
            activeInstance.BringToFront();
            return;
        }
        activeInstance = new PairDialog(store, port, ips);
        activeInstance.FormClosed += (s, e) => activeInstance = null;
        activeInstance.Show();
        activeInstance.Activate();
    }

    public static void NotifyCountChanged() {
        if (activeInstance == null || activeInstance.IsDisposed || !activeInstance.IsHandleCreated) return;
        try {
            activeInstance.BeginInvoke((Action)(() => {
                if (!activeInstance.IsDisposed) activeInstance.UpdateCount();
            }));
        } catch {}
    }

    private PairDialog(PairingStore store, int port, List<string> ips) {
        this.store = store;
        this.port = port;

        Text = "RustKey 60% — Pair Device";
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = false;
        MinimizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Color.FromArgb(11, 13, 20);
        ForeColor = Color.FromArgb(232, 236, 245);
        ClientSize = new Size(360, 488);
        Font = new Font("Segoe UI", 9f);

        var title = new Label {
            Text = "Pair Perangkat Baru (Wi-Fi / USB)",
            Font = new Font("Segoe UI", 11f, FontStyle.Bold),
            ForeColor = Color.FromArgb(226, 232, 240),
            Location = new Point(16, 12),
            Size = new Size(328, 24),
            TextAlign = ContentAlignment.MiddleCenter
        };
        Controls.Add(title);

        var ipHint = new Label {
            Text = "Alamat IP PC:",
            ForeColor = Color.FromArgb(148, 163, 184),
            Location = new Point(18, 44),
            Size = new Size(92, 22),
            TextAlign = ContentAlignment.MiddleLeft
        };
        Controls.Add(ipHint);

        ipBox = new ComboBox {
            DropDownStyle = ComboBoxStyle.DropDownList,
            Location = new Point(110, 42),
            Size = new Size(232, 24),
            BackColor = Color.FromArgb(23, 28, 43),
            ForeColor = Color.FromArgb(238, 242, 255)
        };
        ipBox.SelectedIndexChanged += (s, e) => RenderQr();
        Controls.Add(ipBox);

        var qrFrame = new Panel {
            BackColor = Color.White,
            Location = new Point(55, 76),
            Size = new Size(250, 250),
            Padding = new Padding(8)
        };
        qrBox = new PictureBox {
            Dock = DockStyle.Fill,
            SizeMode = PictureBoxSizeMode.Zoom,
            BackColor = Color.White
        };
        qrFrame.Controls.Add(qrBox);
        Controls.Add(qrFrame);

        ipPortLabel = new Label {
            Font = new Font("Consolas", 13f, FontStyle.Bold),
            ForeColor = Color.FromArgb(147, 197, 253),
            Location = new Point(16, 336),
            Size = new Size(328, 26),
            TextAlign = ContentAlignment.MiddleCenter
        };
        Controls.Add(ipPortLabel);

        string pinFormatted = store.PairingPin.Length == 6
            ? store.PairingPin.Substring(0, 3) + " " + store.PairingPin.Substring(3, 3)
            : store.PairingPin;

        pinLabel = new Label {
            Text = "PIN: " + pinFormatted,
            Font = new Font("Consolas", 20f, FontStyle.Bold),
            ForeColor = Color.FromArgb(74, 222, 128),
            Location = new Point(16, 362),
            Size = new Size(328, 36),
            TextAlign = ContentAlignment.MiddleCenter
        };
        Controls.Add(pinLabel);

        var subHint = new Label {
            Text = "Scan QR atau masukkan IP:PORT + PIN 6 digit sekali saja.\nPerangkat yang sudah paired akan auto-connect.",
            ForeColor = Color.FromArgb(148, 163, 184),
            Font = new Font("Segoe UI", 8f),
            Location = new Point(16, 400),
            Size = new Size(328, 30),
            TextAlign = ContentAlignment.MiddleCenter
        };
        Controls.Add(subHint);

        countLabel = new Label {
            ForeColor = Color.FromArgb(203, 213, 225),
            Font = new Font("Segoe UI", 8.5f),
            Location = new Point(16, 434),
            Size = new Size(328, 18),
            TextAlign = ContentAlignment.MiddleCenter
        };
        Controls.Add(countLabel);

        var btnCopy = MakeButton("Salin Payload", new Point(16, 454), new Size(158, 28), Color.FromArgb(37, 99, 235));
        btnCopy.Click += (s, e) => {
            if (!string.IsNullOrEmpty(currentPayload)) {
                Clipboard.SetText(currentPayload);
                MessageBox.Show(this, "Payload pairing disalin:\n" + currentPayload, "RustKey 60%", MessageBoxButtons.OK, MessageBoxIcon.Information);
            }
        };
        Controls.Add(btnCopy);

        var btnReset = MakeButton("Reset Perangkat", new Point(186, 454), new Size(158, 28), Color.FromArgb(51, 65, 85));
        btnReset.Click += (s, e) => {
            var res = MessageBox.Show(this, "Hapus semua perangkat yang sudah paired dari trusted_devices.json?", "Konfirmasi Reset", MessageBoxButtons.YesNo, MessageBoxIcon.Warning);
            if (res == DialogResult.Yes) {
                store.ClearAllDevices();
                UpdateCount();
            }
        };
        Controls.Add(btnReset);

        RefreshData(ips);
    }

    private static Button MakeButton(string text, Point loc, Size size, Color bg) {
        var b = new Button {
            Text = text,
            Location = loc,
            Size = size,
            FlatStyle = FlatStyle.Flat,
            BackColor = bg,
            ForeColor = Color.White,
            Font = new Font("Segoe UI", 8.5f, FontStyle.Bold)
        };
        b.FlatAppearance.BorderSize = 0;
        return b;
    }

    private void RefreshData(List<string> ips) {
        string prev = ipBox.SelectedItem as string;
        ipBox.Items.Clear();
        if (ips == null || ips.Count == 0) {
            ipBox.Items.Add("127.0.0.1");
        } else {
            foreach (string ip in ips) ipBox.Items.Add(ip);
        }
        int idx = prev != null ? ipBox.Items.IndexOf(prev) : -1;
        ipBox.SelectedIndex = idx >= 0 ? idx : 0;
        UpdateCount();
        RenderQr();
    }

    private void UpdateCount() {
        countLabel.Text = "Perangkat tersimpan: " + store.TrustedCount();
    }

    private void RenderQr() {
        string ip = ipBox.SelectedItem as string;
        if (string.IsNullOrEmpty(ip)) ip = "127.0.0.1";
        currentPayload = "rustkey://" + ip + ":" + port + "/" + store.MasterToken;
        ipPortLabel.Text = ip + ":" + port;
        try {
            var old = qrBox.Image;
            qrBox.Image = QrEncoder.RenderBitmap(currentPayload, 6, 4);
            if (old != null) old.Dispose();
        } catch (Exception ex) {
            ipPortLabel.Text = "QR Error: " + ex.Message;
        }
    }
}
