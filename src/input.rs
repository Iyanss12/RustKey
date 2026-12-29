//! Native Windows keyboard injection via user32.dll SendInput (zero external crates).

use std::mem::size_of;

const INPUT_KEYBOARD: u32 = 1;
const KEYEVENTF_EXTENDEDKEY: u32 = 0x0001;
const KEYEVENTF_KEYUP: u32 = 0x0002;
const KEYEVENTF_SCANCODE: u32 = 0x0008;
const MAPVK_VK_TO_VSC: u32 = 0;

#[repr(C)]
#[derive(Copy, Clone)]
struct KeybdInput {
    w_vk: u16,
    w_scan: u16,
    dw_flags: u32,
    time: u32,
    dw_extra_info: usize,
}

#[repr(C)]
#[derive(Copy, Clone)]
struct MouseInput {
    dx: i32,
    dy: i32,
    mouse_data: u32,
    dw_flags: u32,
    time: u32,
    dw_extra_info: usize,
}

#[repr(C)]
#[derive(Copy, Clone)]
union InputUnion {
    ki: KeybdInput,
    mi: MouseInput,
}

#[repr(C)]
#[derive(Copy, Clone)]
struct Input {
    r#type: u32,
    u: InputUnion,
}

#[link(name = "user32")]
extern "system" {
    fn SendInput(c_inputs: u32, p_inputs: *const Input, cb_size: i32) -> u32;
    fn MapVirtualKeyW(u_code: u32, u_map_type: u32) -> u32;
}

fn is_extended(vk: u16) -> bool {
    matches!(
        vk,
        0x21..=0x28 // PgUp, PgDn, End, Home, Left, Up, Right, Down
        | 0x2D | 0x2E // Ins, Del
        | 0x5B | 0x5C | 0x5D // LWin, RWin, Apps
        | 0xA3 | 0xA5 // RCtrl, RAlt
        | 0x2C // PrintScreen
    )
}

pub fn send_vk(vk: u16, down: bool) {
    let scan = unsafe { MapVirtualKeyW(vk as u32, MAPVK_VK_TO_VSC) } as u16;
    let mut flags = 0u32;
    if is_extended(vk) {
        flags |= KEYEVENTF_EXTENDEDKEY;
    }
    if !down {
        flags |= KEYEVENTF_KEYUP;
    }
    let inp = Input {
        r#type: INPUT_KEYBOARD,
        u: InputUnion {
            ki: KeybdInput {
                w_vk: vk,
                w_scan: scan,
                dw_flags: flags,
                time: 0,
                dw_extra_info: 0,
            },
        },
    };
    unsafe {
        SendInput(1, &inp, size_of::<Input>() as i32);
    }
}

pub fn release_modifiers() {
    for vk in [0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5, 0x5B, 0x5C] {
        send_vk(vk, false);
    }
}

/// Maps key code names from the 60% mobile keyboard to Windows Virtual-Key codes.
pub fn name_to_vk(name: &str) -> Option<u16> {
    Some(match name {
        "ESC" => 0x1B,
        "GRAVE" => 0xC0,
        "1" => 0x31, "2" => 0x32, "3" => 0x33, "4" => 0x34, "5" => 0x35,
        "6" => 0x36, "7" => 0x37, "8" => 0x38, "9" => 0x39, "0" => 0x30,
        "MINUS" => 0xBD,
        "EQUAL" => 0xBB,
        "BKSP" => 0x08,
        "TAB" => 0x09,
        "Q" => 0x51, "W" => 0x57, "E" => 0x45, "R" => 0x52, "T" => 0x54,
        "Y" => 0x59, "U" => 0x55, "I" => 0x49, "O" => 0x4F, "P" => 0x50,
        "LBRACKET" => 0xDB,
        "RBRACKET" => 0xDD,
        "BSLASH" => 0xDC,
        "CAPS" => 0x14,
        "A" => 0x41, "S" => 0x53, "D" => 0x44, "F" => 0x46, "G" => 0x47,
        "H" => 0x48, "J" => 0x4A, "K" => 0x4B, "L" => 0x4C,
        "SEMI" => 0xBA,
        "QUOTE" => 0xDE,
        "ENTER" => 0x0D,
        "LSHIFT" => 0xA0,
        "RSHIFT" => 0xA1,
        "Z" => 0x5A, "X" => 0x58, "C" => 0x43, "V" => 0x56, "B" => 0x42,
        "N" => 0x4E, "M" => 0x4D,
        "COMMA" => 0xBC,
        "DOT" => 0xBE,
        "SLASH" => 0xBF,
        "LCTRL" => 0xA2,
        "RCTRL" => 0xA3,
        "LWIN" => 0x5B,
        "LALT" => 0xA4,
        "RALT" => 0xA5,
        "SPACE" => 0x20,
        "APPS" => 0x5D,
        // Fn layer keys
        "F1" => 0x70, "F2" => 0x71, "F3" => 0x72, "F4" => 0x73,
        "F5" => 0x74, "F6" => 0x75, "F7" => 0x76, "F8" => 0x77,
        "F9" => 0x78, "F10" => 0x79, "F11" => 0x7A, "F12" => 0x7B,
        "UP" => 0x26, "DOWN" => 0x28, "LEFT" => 0x25, "RIGHT" => 0x27,
        "DEL" => 0x2E, "INS" => 0x2D, "HOME" => 0x24, "END" => 0x23,
        "PGUP" => 0x21, "PGDN" => 0x22, "PRTSC" => 0x2C,
        "VOL_UP" => 0xAF, "VOL_DOWN" => 0xAE, "VOL_MUTE" => 0xAD,
        _ => return None,
    })
}

#[allow(dead_code)]
pub fn _keep_scancode_const() -> u32 {
    KEYEVENTF_SCANCODE
}
