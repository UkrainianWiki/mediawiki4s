// Without this a console window opens beside the app's on Windows.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

use mediawiki4s_popular::window;
use tauri::RunEvent;

fn main() {
    tauri::Builder::default()
        .setup(|app| Ok(window::open(app)?))
        .build(tauri::generate_context!())
        .expect("the app's own configuration")
        .run(|app, event| {
            if let RunEvent::Exit = event {
                window::close(app);
            }
        });
}
