//! Pairing codes, and connecting said for somebody who has never heard of a server.

use base64::Engine;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Pairing { pub url: String, pub token: String, pub cf_id: String, pub cf_secret: String }

/// A `KEEP1-` code from the web app, or the link its QR code holds. Spaces and line breaks are ignored.
pub fn read_pair_code(raw: &str) -> Option<Pairing> {
    let code: String = raw.chars().filter(|c| !c.is_whitespace()).collect();
    let code = code.strip_prefix("turbokeep://pair?code=").unwrap_or(&code);
    let body = code.strip_prefix("KEEP1-")?.trim_end_matches('=');
    let bytes = base64::engine::general_purpose::URL_SAFE_NO_PAD.decode(body).ok()?;
    let j: serde_json::Value = serde_json::from_slice(&bytes).ok()?;
    let url = j.get("u")?.as_str()?.trim().trim_end_matches('/').to_string();
    let token = j.get("t")?.as_str()?.to_string();
    let lower = url.to_ascii_lowercase();
    let host = lower.strip_prefix("https://").or_else(|| lower.strip_prefix("http://"))?;
    if token.is_empty() || host.starts_with(|c: char| c == '/' || c.is_whitespace()) || host.is_empty() { return None; }
    let text = |k: &str| j.get(k).and_then(|v| v.as_str()).unwrap_or("").to_string();
    Some(Pairing { url, token, cf_id: text("i"), cf_secret: text("s") })
}

/// What is wrong with a code, or `None` when it is a good one.
pub fn code_problem(raw: &str) -> Option<&'static str> {
    if read_pair_code(raw).is_some() { None }
    else if raw.contains("KEEP1-") { Some("Part of this code is missing. Copy all of it.") }
    else { Some("This isn't a TurboKeep code. They start with KEEP1.") }
}

/// What the one button under a failure does: the same again, the camera for another code, or back to the start.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Fix { Again, Scan, Start }

impl Fix {
    pub fn label(self) -> &'static str { if self == Fix::Scan { "Scan again" } else { "Try again" } }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Failure { pub why: &'static str, pub fix: Fix, pub detail: String }

/// `status` 0: the server could not be reached. `code`: it was tried with a pairing code, not a username and password.
pub fn failure_of(status: u16, detail: &str, code: bool) -> Failure {
    let (why, fix) = match (status, code) {
        (0, _) => ("TurboKeep didn't answer. Is it switched on, and is this phone online?", Fix::Again),
        (401, true) => ("This code has stopped working. Make a new one on your computer.", Fix::Scan),
        (401, false) => ("That username or password isn't right.", Fix::Start),
        (403, true) => ("This code can't let this phone in. Make a new one on your computer.", Fix::Scan),
        (403, false) => ("Something in front of TurboKeep turned this phone away. A code from your computer gets it past.", Fix::Start),
        (429, _) => ("That was wrong too many times. Wait a few minutes.", Fix::Start),
        (502, c) => ("Something answered, but it wasn't TurboKeep. Make a new code on your computer.", if c { Fix::Scan } else { Fix::Start }),
        _ => ("TurboKeep answered, but something went wrong there.", Fix::Again),
    };
    Failure { why, fix, detail: detail.into() }
}
