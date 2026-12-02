use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jstring};
use jni::JNIEnv;
use std::ptr;
use url::Url;

#[no_mangle]
pub extern "system" fn Java_com_etuza_mediadownloader_MainActivity_nativeValidateTelegramLink(
    mut env: JNIEnv, _class: JClass, input: JString,
) -> jboolean {
    let raw: String = match env.get_string(&input) { Ok(v) => v.into(), Err(_) => return 0 };
    if validate_public_post_link(&raw) { 1 } else { 0 }
}

#[no_mangle]
pub extern "system" fn Java_com_etuza_mediadownloader_MainActivity_nativeParseTelegramEmbedHtml(
    mut env: JNIEnv, _class: JClass, input: JString,
) -> jstring {
    let html: String = match env.get_string(&input) { Ok(v) => v.into(), Err(_) => return ptr::null_mut() };
    let video_url = extract_video_url(&html);
    let json = format!("{{\"video_url\":\"{}\"}}", json_escape(&video_url));
    match env.new_string(json) {
        Ok(value) => value.into_raw(),
        Err(_) => ptr::null_mut(),
    }
}

pub fn validate_public_post_link(raw: &str) -> bool {
    let parsed = match Url::parse(raw.trim()) { Ok(v) => v, Err(_) => return false };
    if parsed.scheme() != "https" || !matches!(parsed.host_str(), Some("t.me") | Some("telegram.me")) { return false; }
    let parts: Vec<&str> = parsed.path().trim_matches('/').split('/').collect();
    parts.len() == 2 && !parts[0].is_empty() && parts[0] != "s" && parts[0] != "c" && parts[1].parse::<u64>().is_ok()
}

fn extract_video_url(html: &str) -> String {
    let lower = html.to_ascii_lowercase();
    for tag in ["<video", "<source"] {
        let mut offset = 0usize;
        while offset < lower.len() {
            let Some(found) = lower[offset..].find(tag) else { break; };
            let start = offset + found;
            let Some(end_rel) = lower[start..].find('>') else { break; };
            let end = start + end_rel;
            let tag_html = &html[start..=end];
            let tag_lower = &lower[start..=end];
            let is_video = tag == "<video"
                || tag_lower.contains("type=\"video/")
                || tag_lower.contains("type='video/");
            if is_video {
                if let Some(src_pos) = tag_lower.find("src") {
                    let after = &tag_html[src_pos + 3..];
                    if let Some(eq) = after.find('=') {
                        let value = after[eq + 1..].trim_start();
                        if value.len() > 1 {
                            let quote = value.chars().next().unwrap_or('"');
                            if quote == '"' || quote == '\'' {
                                if let Some(close) = value[1..].find(quote) {
                                    let candidate = decode_html_entities(&value[1..1 + close]);
                                    if candidate.starts_with("https://") {
                                        return candidate;
                                    }
                                }
                            } else {
                                let candidate = value.split_whitespace().next().unwrap_or("").trim_end_matches('/');
                                if candidate.starts_with("https://") {
                                    return decode_html_entities(candidate);
                                }
                            }
                        }
                    }
                }
            }
            offset = end + 1;
        }
    }
    String::new()
}

fn decode_html_entities(value: &str) -> String {
    value.replace("&amp;", "&")
        .replace("&#x2F;", "/")
        .replace("&#x2f;", "/")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}

fn json_escape(value: &str) -> String {
    value.replace('\\', "\\\\")
        .replace('"', "\\\"")
        .replace('\n', "\\n")
        .replace('\r', "\\r")
        .replace('\t', "\\t")
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn public_post() { assert!(validate_public_post_link("https://t.me/samplechannel/123")); }
    #[test] fn query_is_allowed() { assert!(validate_public_post_link("https://t.me/samplechannel/123?single")); }
    #[test] fn private_post_rejected() { assert!(!validate_public_post_link("https://t.me/c/12345/123")); }
    #[test] fn video_source_is_extracted() {
        let html = r#"<video controls><source src="https://cdn.example/video.mp4?token=abc&amp;v=1" type="video/mp4"></video>"#;
        assert_eq!(extract_video_url(html), "https://cdn.example/video.mp4?token=abc&v=1");
    }
}
