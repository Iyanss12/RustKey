mod input;
mod ws;

use std::fs;
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::PathBuf;
use std::sync::Arc;
use std::thread;
use std::time::{SystemTime, UNIX_EPOCH};

const UI_HTML: &str = include_str!("ui.html");
const MANIFEST_JSON: &str = r##"{"name":"RustKey 60%","short_name":"RustKey","display":"fullscreen","orientation":"landscape","background_color":"#0b0d14","theme_color":"#0b0d14","start_url":"/"}"##;

fn load_or_create_token() -> String {
    let path = token_path();
    if let Ok(existing) = fs::read_to_string(&path) {
        let t = existing.trim().to_string();
        if t.len() >= 16 {
            return t;
        }
    }
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let pid = std::process::id() as u128;
    let mixed = nanos ^ (pid << 64) ^ 0xA5C3_F19E_28D7_4B01u128;
    let token = format!("{:032x}", mixed);
    let _ = fs::write(&path, &token);
    token
}

fn token_path() -> PathBuf {
    std::env::current_exe()
        .ok()
        .and_then(|p| p.parent().map(|d| d.join("rustkey.token")))
        .unwrap_or_else(|| PathBuf::from("rustkey.token"))
}

fn extract_query_param<'a>(path: &'a str, key: &str) -> Option<&'a str> {
    let (_, q) = path.split_once('?')?;
    for pair in q.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            if k == key {
                return Some(v);
            }
        }
    }
    None
}

fn handle_client(mut stream: TcpStream, token: Arc<String>) {
    let _ = stream.set_nodelay(true);
    let mut buf = [0u8; 4096];
    let n = match stream.read(&mut buf) {
        Ok(n) if n > 0 => n,
        _ => return,
    };
    let req = String::from_utf8_lossy(&buf[..n]);
    let mut lines = req.lines();
    let first = match lines.next() {
        Some(l) => l,
        None => return,
    };
    let mut parts = first.split_whitespace();
    let _method = parts.next().unwrap_or("");
    let path = parts.next().unwrap_or("/");

    let mut ws_key = None;
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            if k.eq_ignore_ascii_case("sec-websocket-key") {
                ws_key = Some(v.trim().to_string());
            }
        }
    }

    // WebSocket endpoint: /ws?token=<SECRET>
    if path.starts_with("/ws") {
        let valid = extract_query_param(path, "token") == Some(token.as_str());
        if !valid {
            let _ = stream.write_all(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\n\r\nForbidden");
            return;
        }
        if let Some(key) = ws_key {
            if ws::accept_handshake(&mut stream, &key).is_ok() {
                while let Ok(Some(msg)) = ws::read_text_frame(&mut stream) {
                    if let Some((act, name)) = msg.split_once(':') {
                        if let Some(vk) = input::name_to_vk(name) {
                            match act {
                                "D" => input::send_vk(vk, true),
                                "U" => input::send_vk(vk, false),
                                "T" => {
                                    input::send_vk(vk, true);
                                    input::send_vk(vk, false);
                                }
                                _ => {}
                            }
                        }
                    } else if msg == "REL" {
                        input::release_modifiers();
                    }
                }
                input::release_modifiers();
            }
        }
        return;
    }

    if path.starts_with("/manifest.json") {
        let resp = format!(
            "HTTP/1.1 200 OK\r\nContent-Type: application/manifest+json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            MANIFEST_JSON.len(),
            MANIFEST_JSON
        );
        let _ = stream.write_all(resp.as_bytes());
        return;
    }

    if path.starts_with("/health") {
        let _ = stream.write_all(b"HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok");
        return;
    }

    // Serve UI only if valid token is provided in query (?token=...) so strangers on public Wi-Fi get 403
    if extract_query_param(path, "token") != Some(token.as_str()) {
        let body = "403 Forbidden - Perangkat tidak diotorisasi.";
        let resp = format!(
            "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            body.len(),
            body
        );
        let _ = stream.write_all(resp.as_bytes());
        return;
    }

    let resp = format!(
        "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
        UI_HTML.len(),
        UI_HTML
    );
    let _ = stream.write_all(resp.as_bytes());
}

fn main() {
    let port: u16 = std::env::args()
        .nth(1)
        .and_then(|s| s.parse().ok())
        .unwrap_or(8765);
    let token = Arc::new(load_or_create_token());
    let listener = TcpListener::bind(("0.0.0.0", port))
        .unwrap_or_else(|e| panic!("Gagal bind port {port}: {e}"));
    println!("RustKey PC listening on 0.0.0.0:{port}");
    println!("TOKEN={}", token);
    for stream in listener.incoming().flatten() {
        let t = Arc::clone(&token);
        thread::spawn(move || handle_client(stream, t));
    }
}
