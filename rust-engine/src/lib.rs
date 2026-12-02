use jni::objects::{JClass, JString};
use jni::sys::jboolean;
use jni::JNIEnv;
use url::Url;

/// Rust-side validation for public Telegram post links.
/// Media bytes and Telegram credentials remain on the authorized backend.
#[no_mangle]
pub extern "system" fn Java_com_etuza_mediadownloader_MainActivity_nativeValidateTelegramLink(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jboolean {
    let raw: String = match env.get_string(&input) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    if validate_public_post_link(&raw) { 1 } else { 0 }
}

pub fn validate_public_post_link(raw: &str) -> bool {
    let parsed = match Url::parse(raw.trim()) {
        Ok(value) => value,
        Err(_) => return false,
    };
    let host_ok = matches!(parsed.host_str(), Some("t.me") | Some("telegram.me"));
    if !host_ok || parsed.scheme() != "https" { return false; }
    let parts: Vec<&str> = parsed.path().trim_matches('/').split('/').collect();
    if parts.len() != 2 || parts[0] == "s" || parts[0] == "c" { return false; }
    !parts[0].is_empty() && parts[1].parse::<u64>().is_ok()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn accepts_public_post() {
        assert!(validate_public_post_link("https://t.me/samplechannel/123"));
    }
    #[test] fn rejects_private_post() {
        assert!(!validate_public_post_link("https://t.me/c/12345/123"));
    }
}
