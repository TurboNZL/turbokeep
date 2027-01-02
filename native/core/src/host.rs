//! The core as a host on the other side of a language border sees it: a name and JSON in, JSON out. What it means is in `app` and `screens`.

use crate::app::{Core, Deed};
use crate::pair::code_problem;
use crate::screens::words;
use serde_json::{json, Map, Value};
use std::collections::BTreeMap;

fn deed(d: Deed) -> Value {
    match d {
        Deed::Request { id, request } => {
            let headers: Map<String, Value> = request.headers.into_iter().map(|(k, v)| (k.to_string(), v.into())).collect();
            json!({ "do": "request", "id": id, "method": request.method, "url": request.url, "headers": headers, "body": request.body })
        }
        Deed::Keep { key, value } => json!({ "do": "keep", "key": key, "value": value }),
        Deed::Copy(text) => json!({ "do": "copy", "text": text }),
        Deed::Scan => json!({ "do": "scan" }),
        Deed::Open(url) => json!({ "do": "open", "url": url }),
        Deed::Widgets => json!({ "do": "widgets" }),
        Deed::Say { text, undo, ms } => json!({ "do": "say", "text": text, "undo": undo.then(|| json!({ "act": "undo" })), "ms": ms }),
        Deed::Leave => json!({ "do": "leave" }),
    }
}

impl Core {
    /// `hello`, `screen` and `code` answer with what was asked; everything else with the deeds it led to.
    pub fn call(&mut self, name: &str, args: &str) -> String {
        let a: Value = serde_json::from_str(args).unwrap_or_default();
        if let Some(n) = a["now"].as_u64() { self.now = n; }
        if let Some(o) = a["offset"].as_i64() { self.offset = o as i32; }
        let text = |k: &str| a[k].as_str().unwrap_or("");
        match name {
            // the look while nobody has chosen one
            "hello" => return json!({ "words": words(), "look": { "style": "liquid", "palette": "purple", "follow": true } }).to_string(),
            "screen" => return serde_json::to_string(&self.window()).unwrap_or_default(),
            "code" => return json!({ "wrong": code_problem(text("text")) }).to_string(),
            "start" => { let kept: BTreeMap<String, Value> = serde_json::from_value(a["kept"].clone()).unwrap_or_default(); self.start(&kept); }
            "act" => self.act(text("act"), &a["of"], &a["value"], &a["fields"], text("id")),
            "answer" => self.answer(a["id"].as_u64().unwrap_or(0), a["status"].as_u64().unwrap_or(0) as u16, text("body")),
            "link" => self.ask_to_pair(text("text")),
            "tick" => self.tick(),
            // leaving the app
            "flush" => self.flush(),
            // back in the app: what is on screen may have changed elsewhere
            "wake" => self.refresh(),
            _ => return json!({ "error": format!("no question {name}") }).to_string(),
        }
        json!({ "deeds": self.take_deeds().into_iter().map(deed).collect::<Vec<_>>() }).to_string()
    }
}
