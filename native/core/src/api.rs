//! The server's JSON API, signed in with a token. The core says what to send and reads what comes back; the app only carries it.
//! The app must not follow redirects: one means that Cloudflare Access turned the request away.

use crate::note::Note;
use serde_json::{json, Value};

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Server { pub url: String, pub token: String, pub cf_id: String, pub cf_secret: String }

#[derive(Clone, Debug, PartialEq)]
pub struct Request { pub method: &'static str, pub url: String, pub headers: Vec<(&'static str, String)>, pub body: Option<String> }

/// `status` 0: the server could not be reached. `theirs`: on a 409, the note as it is on the server.
#[derive(Clone, Debug, PartialEq)]
pub struct ApiError { pub status: u16, pub message: String, pub theirs: Option<Note> }

impl ApiError {
    pub fn new(status: u16, message: impl Into<String>) -> Self { ApiError { status, message: message.into(), theirs: None } }
}

/// As Java's `URLEncoder` does it, which is what the server has been getting.
pub fn enc(v: &str) -> String {
    v.bytes().map(|b| match b {
        b'a'..=b'z' | b'A'..=b'Z' | b'0'..=b'9' | b'.' | b'-' | b'*' | b'_' => (b as char).to_string(),
        b' ' => "+".into(),
        _ => format!("%{b:02X}"),
    }).collect()
}

impl Server {
    pub fn new(address: &str, token: &str) -> Self { Server { url: address.trim().trim_end_matches('/').into(), token: token.into(), ..Server::default() } }

    pub fn has_access(&self) -> bool { !self.cf_id.is_empty() && !self.cf_secret.is_empty() }

    pub fn request(&self, method: &'static str, path: &str, body: Option<Value>) -> Request {
        let mut headers = Vec::new();
        if !self.token.is_empty() { headers.push(("Authorization", format!("Bearer {}", self.token))); }
        if self.has_access() {
            headers.push(("CF-Access-Client-Id", self.cf_id.clone()));
            headers.push(("CF-Access-Client-Secret", self.cf_secret.clone()));
        }
        if body.is_some() { headers.push(("Content-Type", "application/json".into())); }
        Request { method, url: format!("{}{path}", self.url), headers, body: body.map(|b| b.to_string()) }
    }

    pub fn notes(&self, query: &[(&str, String)]) -> Request {
        let q: Vec<String> = query.iter().map(|(k, v)| format!("{k}={}", enc(v))).collect();
        self.request("GET", &format!("/api/notes?{}", q.join("&")), None)
    }

    /// `base`: the `updatedAt` last seen; a change of title or text made elsewhere since then is a 409 instead of being overwritten.
    pub fn update(&self, id: &str, patch: &Value, base: Option<&str>) -> Request {
        let mut body = patch.clone();
        if let Some(b) = base { body["base"] = json!(b); }
        self.request("PATCH", &format!("/api/notes/{id}"), Some(body))
    }

    pub fn move_note(&self, id: &str, above: Option<&str>, below: Option<&str>) -> Request {
        self.request("POST", &format!("/api/notes/{id}/move"), Some(json!({ "above": above, "below": below })))
    }

    fn access_refused(&self) -> &'static str {
        if self.has_access() {
            "Cloudflare Access turned this phone away: the service token is wrong, was replaced, or no Service Auth policy lets it in. Save a new one in TurboKeep on your computer (Settings > This app > Pair a phone) and pair again."
        } else {
            "Cloudflare Access turned this phone away, and it has no service token. In TurboKeep on your computer, open Settings > This app > Pair a phone, save the service token there and make a new code."
        }
    }

    /// The JSON of a good answer, or what went wrong. `status` 0 is for a request that never got an answer.
    pub fn read(&self, status: u16, body: &str) -> Result<Value, ApiError> {
        if status == 0 { return Err(ApiError::new(0, "Cannot reach the server")); }
        let parsed: Option<Value> = serde_json::from_str(body).ok().filter(|v: &Value| v.is_object() || v.is_array());
        if (200..300).contains(&status) {
            // a success that is not JSON is not TurboKeep (a sign-in page, a proxy's error page)
            return parsed.ok_or_else(|| {
                let more = if self.has_access() { "" } else { self.access_refused() };
                ApiError::new(502, format!("The address answered, but not like TurboKeep. {more}").trim())
            });
        }
        let object = parsed.filter(Value::is_object);
        if (300..400).contains(&status) || (object.is_none() && (status == 401 || status == 403)) {
            return Err(ApiError::new(403, self.access_refused()));
        }
        let message = object.as_ref().and_then(|o| o["error"].as_str()).filter(|m| !m.is_empty()).map_or_else(|| format!("Server said {status}"), Into::into);
        let theirs = object.and_then(|o| serde_json::from_value(o.get("note")?.clone()).ok());
        Err(ApiError { status, message, theirs })
    }
}
