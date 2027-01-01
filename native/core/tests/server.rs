//! The phone's `ApiTest`, and the saving and keeping cases of `ModelTest`.

use keep_core::api::*;
use keep_core::note::{Note, EXCERPT};
use keep_core::save::*;
use keep_core::whole::Whole;
use serde_json::json;

fn gated(id: &str, secret: &str) -> Server { Server { cf_id: id.into(), cf_secret: secret.into(), ..Server::new(" http://x/ ", "tk_good") } }
const LOGIN_PAGE: u16 = 302;

#[test]
fn the_service_token_goes_with_every_request() {
    let r = gated("id.access", "right").request("GET", "/api/health", None);
    assert_eq!(r.url, "http://x/api/health");
    for h in [("Authorization", "Bearer tk_good"), ("CF-Access-Client-Id", "id.access"), ("CF-Access-Client-Secret", "right")] { assert!(r.headers.contains(&(h.0, h.1.to_string()))); }
    assert_eq!(gated("id", "s").read(200, r#"{"ok":true,"version":"v1"}"#).unwrap()["version"], "v1");
}

#[test]
fn being_turned_away_is_said() {
    assert!(Server::new("http://x", "tk").read(LOGIN_PAGE, "").unwrap_err().message.contains("it has no service token"));
    assert!(gated("id", "old").read(LOGIN_PAGE, "").unwrap_err().message.contains("the service token is wrong"));
    // the server's own refusal is not blamed on Cloudflare
    assert_eq!(gated("id", "s").read(401, r#"{"error":"Not signed in"}"#).unwrap_err(), ApiError::new(401, "Not signed in"));
    assert_eq!(gated("id", "s").read(403, "<html>").unwrap_err().status, 403);
    assert_eq!(gated("id", "s").read(200, "<html>sign in</html>").unwrap_err().status, 502);
    assert_eq!(gated("id", "s").read(500, "oops").unwrap_err().message, "Server said 500");
    assert_eq!(gated("id", "s").read(0, "").unwrap_err().status, 0);
    let conflict = gated("id", "s").read(409, r#"{"error":"changed","note":{"id":"a","title":"theirs","updatedAt":"v9"}}"#).unwrap_err();
    assert_eq!(conflict.theirs.unwrap().title, "theirs");
}

#[test]
fn requests_are_written_as_the_server_expects_them() {
    let s = Server::new("http://x", "");
    assert_eq!(s.notes(&[("excerpt", "1".into()), ("q", "milk & eggs/ü".into())]).url, "http://x/api/notes?excerpt=1&q=milk+%26+eggs%2F%C3%BC");
    assert_eq!(s.update("a", &json!({"title": "t"}), Some("v1")).body.unwrap(), r#"{"base":"v1","title":"t"}"#);
    assert_eq!(s.move_note("a", None, Some("b")).body.unwrap(), r#"{"above":null,"below":"b"}"#);
    assert!(s.request("DELETE", "/api/notes/a", None).headers.is_empty());
}

fn saved(at: &str) -> Note { Note { id: "a".into(), updated_at: at.into(), ..Note::default() } }

/// Runs the clock on, answering whatever is sent; `conflict` refuses anything not built on "v9".
fn run(s: &mut Saver, now: &mut u64, sent: &mut Vec<(String, Option<String>)>, conflict: bool) {
    let end = *now + 20_000;
    while let Some(due) = s.due().filter(|d| *d <= end) {
        *now = due.max(*now);
        let Some(send) = s.tick(*now) else { break };
        if conflict && send.base.as_deref().is_some_and(|b| b != "v9") {
            s.answered(Err(&ApiError { status: 409, message: "changed".into(), theirs: Some(Note { title: "theirs".into(), ..saved("v9") }) }), *now);
        } else {
            sent.push((send.patch["title"].as_str().unwrap().into(), send.base));
            let v = format!("v{}", sent.len() + 1);
            s.answered(Ok(&saved(&v)), *now);
        }
    }
}

#[test]
fn saves_after_a_pause_and_asks_on_a_conflict() {
    let (mut s, mut now, mut sent) = (Saver::new("v1"), 0, Vec::new());
    s.typed("title", json!("a"), now);
    now += 300;
    assert_eq!(s.tick(now), None);
    s.typed("title", json!("ab"), now);
    run(&mut s, &mut now, &mut sent, false);
    assert_eq!(sent, [("ab".to_string(), Some("v1".to_string()))]);
    s.typed("title", json!("abc"), now);
    run(&mut s, &mut now, &mut sent, true);
    assert_eq!(s.state, State::Conflict);
    s.typed("title", json!("abcd"), now);
    run(&mut s, &mut now, &mut sent, true);
    assert_eq!(sent.len(), 1);
    let send = s.keep_mine().unwrap();
    assert_eq!((send.patch["title"].as_str(), send.base.as_deref()), (Some("abcd"), Some("v9")));
    s.answered(Ok(&saved("v10")), now);
    assert_eq!((s.state, s.base()), (State::Saved, "v10"));
}

#[test]
fn typing_without_a_pause_still_saves_every_few_seconds() {
    let mut s = Saver::new("v1");
    for t in (0..=4000).step_by(500) { s.typed("text", json!("x"), t); if t < 4000 { assert_eq!(s.tick(t), None); } }
    assert!(s.tick(4000).is_some());
}

#[test]
fn a_failed_save_keeps_what_was_typed_and_tries_again() {
    let mut s = Saver::new("v1");
    s.typed("title", json!("old"), 0);
    s.typed("text", json!("body"), 0);
    s.tick(700).unwrap();
    s.typed("title", json!("newer"), 800);
    s.answered(Err(&ApiError::new(0, "Cannot reach the server")), 900);
    assert_eq!((s.state, s.due()), (State::Offline, Some(5900)));
    assert_eq!(s.tick(5900).unwrap().patch, json!({"title": "newer", "text": "body"}));
    s.answered(Err(&ApiError::new(404, "gone")), 6000);
    assert_eq!((s.state, s.dirty(), s.due()), (State::Gone, false, None));
}

#[test]
fn the_saver_follows_a_newer_text_only_while_nothing_was_typed() {
    let mut s = Saver::new("v1");
    assert!(s.follow("v1", "v2"));
    assert!(!s.follow("v1", "v3")); // an answer from before the last one
    s.typed("title", json!("x"), 0);
    assert!(!s.follow("v2", "v4"));
    assert_eq!(s.flush(false).unwrap().base.as_deref(), Some("v2"));
}

#[test]
fn whole_notes_are_kept_and_only_used_for_the_same_text() {
    let long = Note { id: "a-1".into(), text: "x".repeat(900), updated_at: "v1".into(), ..Note::default() };
    let listed = Note { text: long.text[..EXCERPT].into(), pinned: true, ..long.clone() };
    let mut w = Whole::with(Vec::new(), 2);
    assert_eq!(w.of(&listed), None);
    w.keep(&long);
    let back = Whole::with(w.notes().to_vec(), 2).of(&listed).unwrap(); // after a restart, with the list's own pin
    assert_eq!((back.text.len(), back.pinned), (900, true));
    assert_eq!(w.of(&Note { updated_at: "v2".into(), ..listed.clone() }), None);
    assert_eq!(w.of(&Note { id: "b".into(), text: "short".into(), ..Note::default() }).unwrap().text, "short");
    for i in 2..6 { w.keep(&Note { id: format!("a-{i}"), ..long.clone() }); }
    assert_eq!(w.notes().len(), 2);
    w.forget();
    assert_eq!(w.of(&listed), None);
}
