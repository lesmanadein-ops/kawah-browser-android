use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use once_cell::sync::Lazy;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::sync::Mutex;

const DEFAULT_BLOCKED_DOMAINS: &[&str] = &[
    "doubleclick.net",
    "googlesyndication.com",
    "googleadservices.com",
    "google-analytics.com",
    "googletagmanager.com",
    "adservice.google.com",
    "pagead2.googlesyndication.com",
    "ads.pubmatic.com",
    "adnxs.com",
    "taboola.com",
    "outbrain.com",
    "criteo.com",
    "criteo.net",
    "scorecardresearch.com",
    "quantserve.com",
    "connect.facebook.net",
    "an.facebook.com",
    "ads.tiktok.com",
    "analytics.tiktok.com",
    "popads.net",
    "popcash.net",
    "propellerads.com",
    "exoclick.com",
    "mgid.com",
    "rubiconproject.com",
    "openx.net",
];

static ADBLOCK_DOMAINS: Lazy<Mutex<HashSet<String>>> = Lazy::new(|| {
    let mut set = HashSet::new();
    for d in DEFAULT_BLOCKED_DOMAINS {
        set.insert((*d).to_string());
    }
    Mutex::new(set)
});

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TabItem {
    pub id: u64,
    pub title: String,
    pub url: String,
    pub is_ember: bool,
    pub ember_expires_at_ms: i64,
    pub sleeping: bool,
    pub last_active_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BrowserState {
    pub next_id: u64,
    pub active_tab_id: u64,
    pub memory_limit_mb: i32,
    pub adblock_enabled: bool,
    pub blocked_count: u64,
    pub tabs: Vec<TabItem>,
}

static STATE: Lazy<Mutex<BrowserState>> = Lazy::new(|| {
    Mutex::new(BrowserState {
        next_id: 2,
        active_tab_id: 1,
        memory_limit_mb: 350,
        adblock_enabled: true,
        blocked_count: 0,
        tabs: vec![TabItem {
            id: 1,
            title: "Kawah Hidup".to_string(),
            url: "kawah://home".to_string(),
            is_ember: false,
            ember_expires_at_ms: 0,
            sleeping: false,
            last_active_ms: 0,
        }],
    })
});

fn extract_host(url: &str) -> Option<String> {
    let trimmed = url.trim();
    if trimmed.is_empty() || trimmed.starts_with("kawah://") || trimmed.starts_with("about:") {
        return None;
    }
    let after_scheme = match trimmed.find("://") {
        Some(idx) => &trimmed[idx + 3..],
        None => trimmed,
    };
    let host_port = after_scheme.split('/').next()?;
    let host_port = host_port.split('?').next()?;
    let host_port = host_port.split('#').next()?;
    let host_port = host_port.rsplit('@').next()?;
    let host = host_port.split(':').next()?.to_ascii_lowercase();
    if host.is_empty() {
        None
    } else {
        Some(host)
    }
}

fn is_domain_blocked(host: &str, domains: &HashSet<String>) -> bool {
    let mut current = host;
    loop {
        if domains.contains(current) {
            return true;
        }
        match current.find('.') {
            Some(pos) => current = &current[pos + 1..],
            None => return false,
        }
    }
}

fn to_jstring(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_shouldBlockUrl(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
) -> jboolean {
    let url_str: String = match env.get_string(&url) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };

    let enabled = STATE.lock().map(|s| s.adblock_enabled).unwrap_or(true);
    if !enabled {
        return JNI_FALSE;
    }

    if let Some(host) = extract_host(&url_str) {
        let blocked = ADBLOCK_DOMAINS
            .lock()
            .map(|set| is_domain_blocked(&host, &set))
            .unwrap_or(false);
        if blocked {
            if let Ok(mut st) = STATE.lock() {
                st.blocked_count = st.blocked_count.saturating_add(1);
            }
            return JNI_TRUE;
        }
    }

    JNI_FALSE
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_setAdblockEnabled(
    _env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
) {
    if let Ok(mut st) = STATE.lock() {
        st.adblock_enabled = enabled == JNI_TRUE;
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_getBlockedCount(
    _env: JNIEnv,
    _class: JClass,
) -> jlong {
    STATE.lock().map(|s| s.blocked_count as jlong).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_createTab(
    mut env: JNIEnv,
    _class: JClass,
    url: JString,
    is_ember: jboolean,
    ember_minutes: jint,
    now_ms: jlong,
) -> jstring {
    let url_str: String = env.get_string(&url).map(Into::into).unwrap_or_else(|_| "kawah://home".to_string());
    let ember = is_ember == JNI_TRUE;
    let ttl_ms = if ember {
        (ember_minutes.clamp(5, 60) as i64) * 60_000
    } else {
        0
    };

    let tab = if let Ok(mut st) = STATE.lock() {
        let id = st.next_id;
        st.next_id += 1;
        let title = if ember {
            "Tab Bara"
        } else if url_str == "kawah://home" {
            "Kawah Hidup"
        } else {
            "Tab Baru"
        };
        let item = TabItem {
            id,
            title: title.to_string(),
            url: url_str,
            is_ember: ember,
            ember_expires_at_ms: if ember { now_ms + ttl_ms } else { 0 },
            sleeping: false,
            last_active_ms: now_ms,
        };
        st.active_tab_id = id;
        st.tabs.push(item.clone());
        item
    } else {
        return to_jstring(&mut env, "{}");
    };

    let json = serde_json::to_string(&tab).unwrap_or_else(|_| "{}".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_updateTab(
    mut env: JNIEnv,
    _class: JClass,
    tab_id: jlong,
    title: JString,
    url: JString,
    now_ms: jlong,
) {
    let title_str: String = env.get_string(&title).map(Into::into).unwrap_or_default();
    let url_str: String = env.get_string(&url).map(Into::into).unwrap_or_default();

    if let Ok(mut st) = STATE.lock() {
        if let Some(tab) = st.tabs.iter_mut().find(|t| t.id == tab_id as u64) {
            if !title_str.is_empty() {
                tab.title = title_str;
            }
            if !url_str.is_empty() {
                tab.url = url_str;
            }
            tab.sleeping = false;
            tab.last_active_ms = now_ms;
        }
        st.active_tab_id = tab_id as u64;
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_getStateJson(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let json = STATE
        .lock()
        .ok()
        .and_then(|st| serde_json::to_string(&*st).ok())
        .unwrap_or_else(|| "{}".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_sleepBackgroundTabs(
    mut env: JNIEnv,
    _class: JClass,
    keep_tab_id: jlong,
) -> jstring {
    let mut slept_ids: Vec<u64> = Vec::new();
    if let Ok(mut st) = STATE.lock() {
        for tab in st.tabs.iter_mut() {
            if tab.id != keep_tab_id as u64 && !tab.sleeping {
                tab.sleeping = true;
                slept_ids.push(tab.id);
            }
        }
    }
    let json = serde_json::to_string(&slept_ids).unwrap_or_else(|_| "[]".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_collectExpiredEmberTabs(
    mut env: JNIEnv,
    _class: JClass,
    now_ms: jlong,
) -> jstring {
    let mut expired: Vec<u64> = Vec::new();
    if let Ok(mut st) = STATE.lock() {
        st.tabs.retain(|t| {
            let is_expired = t.is_ember && t.ember_expires_at_ms > 0 && now_ms >= t.ember_expires_at_ms;
            if is_expired {
                expired.push(t.id);
            }
            !is_expired
        });
        if st.tabs.is_empty() {
            let id = st.next_id;
            st.next_id += 1;
            st.active_tab_id = id;
            st.tabs.push(TabItem {
                id,
                title: "Kawah Hidup".to_string(),
                url: "kawah://home".to_string(),
                is_ember: false,
                ember_expires_at_ms: 0,
                sleeping: false,
                last_active_ms: now_ms,
            });
        } else if !st.tabs.iter().any(|t| t.id == st.active_tab_id) {
            st.active_tab_id = st.tabs[0].id;
        }
    }
    let json = serde_json::to_string(&expired).unwrap_or_else(|_| "[]".to_string());
    to_jstring(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_shouldAutoSleep(
    _env: JNIEnv,
    _class: JClass,
    used_ram_mb: jint,
) -> jboolean {
    let limit = STATE.lock().map(|s| s.memory_limit_mb).unwrap_or(350);
    if used_ram_mb >= limit {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_setMemoryLimitMb(
    _env: JNIEnv,
    _class: JClass,
    limit_mb: jint,
) {
    if let Ok(mut st) = STATE.lock() {
        st.memory_limit_mb = limit_mb.clamp(120, 2048);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kawah_browser_RustCore_normalizeInputUrl(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let raw: String = env.get_string(&input).map(Into::into).unwrap_or_default();
    let trimmed = raw.trim();
    let out = if trimmed.is_empty() || trimmed == "kawah://home" {
        "kawah://home".to_string()
    } else if trimmed.starts_with("http://") || trimmed.starts_with("https://") {
        trimmed.to_string()
    } else if !trimmed.contains(' ') && trimmed.contains('.') {
        format!("https://{}", trimmed)
    } else {
        let encoded = trimmed
            .bytes()
            .map(|b| match b {
                b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => (b as char).to_string(),
                b' ' => "+".to_string(),
                _ => format!("%{:02X}", b),
            })
            .collect::<String>();
        format!("https://duckduckgo.com/?q={}", encoded)
    };
    to_jstring(&mut env, &out)
}
