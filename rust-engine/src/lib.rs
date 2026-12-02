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


/*
 * Telegram MTProto admin session.
 * The encrypted session string is stored by Android (Keystore-backed storage),
 * never in the repository. Login code and 2FA password are transient inputs.
 */
use grammers_client::{Client as TgClient, SignInError};
use grammers_mtsender::SenderPool;
use grammers_session::storages::MemorySession;
use grammers_stringsession::{export as export_session, restore as restore_session};
use std::sync::{Arc, Mutex, OnceLock};
use tokio::runtime::Runtime;

struct TelegramState {
    client: TgClient,
    session: Arc<MemorySession>,
    login_token: Option<grammers_client::client::LoginToken>,
    password_token: Option<grammers_client::client::PasswordToken>,
    _runner: tokio::task::JoinHandle<()>,
}

static TG_RUNTIME: OnceLock<Runtime> = OnceLock::new();
static TG_STATE: OnceLock<Mutex<Option<TelegramState>>> = OnceLock::new();

fn tg_runtime() -> Result<&'static Runtime, String> {
    TG_RUNTIME.get_or_try_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .map_err(|e| format!("Telegram runtime: {e}"))
    })
}

fn tg_state() -> &'static Mutex<Option<TelegramState>> {
    TG_STATE.get_or_init(|| Mutex::new(None))
}

fn create_tg_state(api_id: i32, saved_session: &str) -> Result<TelegramState, String> {
    let rt = tg_runtime()?;
    let session = Arc::new(MemorySession::default());
    if !saved_session.is_empty() {
        rt.block_on(restore_session(&session, saved_session))
            .map_err(|e| format!("Restore Telegram session: {e}"))?;
    }
    let SenderPool { runner, handle, .. } = SenderPool::new(Arc::clone(&session), api_id);
    let client = TgClient::new(handle);
    let runner = rt.spawn(runner.run());
    Ok(TelegramState {
        client,
        session,
        login_token: None,
        password_token: None,
        _runner: runner,
    })
}

fn with_tg_state<T>(f: impl FnOnce(&mut TelegramState, &Runtime) -> Result<T, String>) -> Result<T, String> {
    let rt = tg_runtime()?;
    let mut guard = tg_state().lock().map_err(|_| "Telegram state lock failed".to_string())?;
    let state = guard.as_mut().ok_or_else(|| "Telegram is not initialized. Start login again.".to_string())?;
    f(state, rt)
}

#[no_mangle]
pub extern "system" fn Java_com_mziki_moviegame_RustEngine_nativeTelegramRequestCode(
    mut env: JNIEnv, _class: JClass, phone: JString, api_id: JString, api_hash: JString, saved: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let phone: String = env.get_string(&phone).map_err(|e| e.to_string())?.into();
        let api_id: String = env.get_string(&api_id).map_err(|e| e.to_string())?.into();
        let api_hash: String = env.get_string(&api_hash).map_err(|e| e.to_string())?.into();
        let saved: String = env.get_string(&saved).map_err(|e| e.to_string())?.into();
        if phone.trim().is_empty() || api_hash.trim().is_empty() {
            return Err("Phone number and Telegram API Hash are required".into());
        }
        let api_id: i32 = api_id.trim().parse().map_err(|_| "Telegram API ID must be a number".to_string())?;
        let rt = tg_runtime()?;
        let mut guard = tg_state().lock().map_err(|_| "Telegram state lock failed".to_string())?;
        if guard.is_none() {
            *guard = Some(create_tg_state(api_id, &saved)?);
        }
        let state = guard.as_mut().unwrap();
        let token = rt.block_on(state.client.request_login_code(phone.trim(), api_hash.trim()))
            .map_err(|e| format!("Telegram could not send login code: {e}"))?;
        state.login_token = Some(token);
        state.password_token = None;
        Ok("CODE_SENT".into())
    })();
    java_string(&mut env, result.unwrap_or_else(|e| format!("ERROR|{e}")))
}

#[no_mangle]
pub extern "system" fn Java_com_mziki_moviegame_RustEngine_nativeTelegramSignIn(
    mut env: JNIEnv, _class: JClass, code: JString, password: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let code: String = env.get_string(&code).map_err(|e| e.to_string())?.into();
        let password: String = env.get_string(&password).map_err(|e| e.to_string())?.into();
        with_tg_state(|state, rt| {
            if let Some(token) = state.password_token.take() {
                if password.trim().is_empty() {
                    state.password_token = Some(token);
                    return Err("TWO_FACTOR_REQUIRED".into());
                }
                rt.block_on(state.client.check_password(token, password.trim()))
                    .map_err(|e| format!("Telegram 2-Step Verification failed: {e}"))?;
            } else {
                let token = state.login_token.take().ok_or_else(|| "No pending Telegram login. Request a new code.".to_string())?;
                match rt.block_on(state.client.sign_in(&token, code.trim())) {
                    Ok(_) => {},
                    Err(SignInError::PasswordRequired(token)) => {
                        state.password_token = Some(token);
                        return Err("TWO_FACTOR_REQUIRED".into());
                    },
                    Err(SignInError::InvalidCode) => return Err("Invalid or expired Telegram code".into()),
                    Err(SignInError::SignUpRequired) => return Err("This Telegram account requires sign-up first".into()),
                    Err(e) => return Err(format!("Telegram sign-in failed: {e}")),
                }
            }
            let saved = rt.block_on(export_session(&*state.session))
                .map_err(|e| format!("Could not save Telegram session: {e}"))?;
            Ok(format!("SIGNED_IN|{saved}"))
        })
    })();
    java_string(&mut env, result.unwrap_or_else(|e| format!("ERROR|{e}")))
}

#[no_mangle]
pub extern "system" fn Java_com_mziki_moviegame_RustEngine_nativeTelegramCheck(
    mut env: JNIEnv, _class: JClass, api_id: JString, saved: JString,
) -> jstring {
    let result = (|| -> Result<String, String> {
        let api_id: String = env.get_string(&api_id).map_err(|e| e.to_string())?.into();
        let saved: String = env.get_string(&saved).map_err(|e| e.to_string())?.into();
        if saved.trim().is_empty() { return Ok("NOT_CONNECTED".into()); }
        let api_id: i32 = api_id.trim().parse().map_err(|_| "Telegram API ID must be a number".to_string())?;
        let rt = tg_runtime()?;
        let mut guard = tg_state().lock().map_err(|_| "Telegram state lock failed".to_string())?;
        if guard.is_none() { *guard = Some(create_tg_state(api_id, &saved)?); }
        let state = guard.as_mut().unwrap();
        let authorized = rt.block_on(state.client.is_authorized())
            .map_err(|e| format!("Telegram session check failed: {e}"))?;
        Ok(if authorized { "CONNECTED".into() } else { "NOT_CONNECTED".into() })
    })();
    java_string(&mut env, result.unwrap_or_else(|e| format!("ERROR|{e}")))
}
