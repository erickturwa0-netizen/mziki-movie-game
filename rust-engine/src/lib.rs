use jni::objects::{JClass, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use std::fs::{self, OpenOptions};
use std::io::{self, Seek, SeekFrom};
use std::path::Path;

fn download_resumable(url: &str, destination: &str) -> Result<String, String> {
    if !(url.starts_with("https://") || url.starts_with("http://")) {
        return Err("Only HTTP and HTTPS media URLs are supported".into());
    }

    let path = Path::new(destination);
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Create folder failed: {e}"))?;
    }

    let existing = fs::metadata(path).map(|m| m.len()).unwrap_or(0);
    let mut request = ureq::get(url);
    if existing > 0 {
        request = request.set("Range", &format!("bytes={existing}-"));
    }

    let response = match request.call() {
        Ok(response) => response,
        Err(ureq::Error::Status(_, response)) => response,
        Err(error) => return Err(format!("Network error: {error}")),
    };

    let status = response.status();
    if status != 200 && status != 206 {
        return Err(format!("Server returned HTTP {status}"));
    }

    let append = existing > 0 && status == 206;
    let mut file = OpenOptions::new()
        .create(true)
        .write(true)
        .append(append)
        .truncate(!append)
        .open(path)
        .map_err(|e| format!("Open destination failed: {e}"))?;

    if append {
        file.seek(SeekFrom::End(0)).map_err(|e| e.to_string())?;
    }

    let mut reader = response.into_reader();
    let copied = io::copy(&mut reader, &mut file)
        .map_err(|e| format!("Download interrupted: {e}"))?;

    let total = file.metadata().map_err(|e| e.to_string())?.len();
    Ok(format!("OK|received={copied}|total={total}|resumed={append}"))
}

fn java_string(env: &mut JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_mziki_moviegame_RustEngine_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    java_string(&mut env, "ETUZA Rust Engine 0.1.0".to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_mziki_moviegame_RustEngine_nativeDownload(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    destination: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let url: String = env.get_string(&url).map_err(|e| e.to_string())?.into();
        let destination: String = env.get_string(&destination).map_err(|e| e.to_string())?.into();
        download_resumable(&url, &destination)
    })();

    java_string(&mut env, result.unwrap_or_else(|e| format!("ERROR|{e}")))
}
