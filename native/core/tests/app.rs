//! The app's state, driven as a host would: what it asks for, what it keeps, and what an answer changes.
use keep_core::app::{Core, Deed};
use keep_core::filter::Page;
use keep_core::note::Note;
use keep_core::save::State;
use serde_json::{json, Value};
use std::collections::BTreeMap;

fn note(id: &str, title: &str, at: f64) -> Value { json!({ "id": id, "title": title, "text": "", "onList": true, "position": at, "updatedAt": "u1", "createdAt": "c1" }) }

fn requests(c: &mut Core) -> Vec<(u64, String, String, Value)> {
    c.take_deeds().into_iter().filter_map(|d| match d {
        Deed::Request { id, request } => Some((id, request.method.to_string(), request.url.replace("https://k.example", ""), request.body.and_then(|b| serde_json::from_str(&b).ok()).unwrap_or_default())),
        _ => None,
    }).collect()
}
fn find<'a>(r: &'a [(u64, String, String, Value)], method: &str, path: &str) -> &'a (u64, String, String, Value) {
    r.iter().find(|x| x.1 == method && x.2.starts_with(path)).unwrap_or_else(|| panic!("no {method} {path} in {r:?}"))
}

/// Signed in, with a list of the notes given.
fn with(notes: Vec<Value>) -> Core {
    let mut c = Core::default();
    c.now = 1_800_000_000_000;
    let kept = BTreeMap::from([("server".to_string(), json!({ "url": "https://k.example", "token": "t" }))]);
    c.start(&kept);
    let r = requests(&mut c);
    c.answer(find(&r, "GET", "/api/notes?").0, 200, &Value::Array(notes).to_string());
    c.take_deeds();
    c
}
fn titles(c: &Core) -> Vec<String> { c.notes().into_iter().map(|n: Note| n.title).collect() }

#[test]
fn a_pairing_code_connects_after_the_server_agrees() {
    let mut c = Core::default();
    c.start(&BTreeMap::new());
    assert!(requests(&mut c).is_empty());
    use base64::Engine;
    let code = format!("KEEP1-{}", base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(json!({ "u": "https://k.example", "t": "tok" }).to_string()));
    c.scanned(&code);
    let r = requests(&mut c);
    c.answer(find(&r, "GET", "/api/health").0, 200, r#"{"version":"1"}"#);
    let r = requests(&mut c);
    c.answer(find(&r, "GET", "/api/auth/me").0, 200, r#"{"user":{"username":"a"}}"#);
    assert!(c.joined && !c.connected());
    c.enter("expressive");
    assert!(c.connected());
    find(&requests(&mut c), "GET", "/api/notes?excerpt=1&list=1");
}

#[test]
fn a_wrong_password_says_so() {
    let mut c = Core::default();
    c.sign_in("k.example", "a", "b", "", "");
    let r = requests(&mut c);
    c.answer(r[0].0, 200, r#"{"version":"1"}"#);
    let r = requests(&mut c);
    c.answer(find(&r, "POST", "/api/auth/login").0, 401, r#"{"error":"no"}"#);
    assert_eq!(c.failure.as_ref().unwrap().why, "That username or password isn't right.");
    assert!(!c.busy);
}

#[test]
fn ticking_off_waits_for_the_tick_then_archives_and_undoes() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    let n = c.notes()[0].clone();
    c.toggle_done(&n);
    assert!(c.finishing("a") && requests(&mut c).is_empty());
    c.now += 460;
    c.tick();
    let r = requests(&mut c);
    assert_eq!(find(&r, "PATCH", "/api/notes/a").3, json!({ "archived": true }));
    assert!(titles(&c).is_empty());
    assert_eq!(c.notice.as_ref().unwrap().text, "Archived “Milk”");
    c.undo();
    assert_eq!(find(&requests(&mut c), "PATCH", "/api/notes/a").3, json!({ "archived": false, "onList": true }));
    assert_eq!(titles(&c), ["Milk"]);
}

#[test]
fn a_change_that_fails_is_taken_back() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    let n = c.notes()[0].clone();
    c.bin(&n);
    assert!(titles(&c).is_empty());
    let r = requests(&mut c);
    c.answer(find(&r, "PATCH", "/api/notes/a").0, 500, r#"{"error":"Disk full"}"#);
    assert_eq!(titles(&c), ["Milk"]);
    assert_eq!(c.notice.as_ref().unwrap().text, "Disk full");
}

#[test]
fn adding_shows_at_once_and_gives_the_words_back_if_it_fails() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    c.draft = "Eggs".into();
    c.add("new", vec![]);
    assert_eq!(titles(&c), ["Eggs", "Milk"]);
    let r = requests(&mut c);
    c.answer(find(&r, "POST", "/api/notes").0, 0, "");
    assert_eq!((titles(&c), c.draft.as_str()), (vec!["Milk".to_string()], "Eggs"));
}

#[test]
fn typing_is_saved_and_still_goes_when_the_note_is_closed_meanwhile() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    c.open_note("a", false);
    requests(&mut c);
    c.typed("text", "two");
    c.now += 700;
    c.tick();
    let r = requests(&mut c);
    let first = find(&r, "PATCH", "/api/notes/a").clone();
    assert_eq!(first.3, json!({ "text": "two", "base": "u1" }));
    c.typed("text", "two pints");
    c.close();
    assert!(requests(&mut c).is_empty());
    let mut saved = note("a", "Milk", 1.0); saved["updatedAt"] = json!("u2"); saved["text"] = json!("two");
    c.answer(first.0, 200, &saved.to_string());
    assert_eq!(find(&requests(&mut c), "PATCH", "/api/notes/a").3, json!({ "text": "two pints", "base": "u2" }));
}

#[test]
fn reopening_a_note_that_could_not_be_saved_shows_what_was_typed() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    c.open_note("a", false);
    requests(&mut c);
    c.typed("text", "two");
    c.close();
    let r = requests(&mut c);
    c.answer(find(&r, "PATCH", "/api/notes/a").0, 0, "");
    c.open_note("a", false);
    assert_eq!(c.open.as_ref().unwrap().note.as_ref().unwrap().text, "two");
    assert_eq!(c.state(), State::Offline);
    c.now += 5000;
    c.tick();
    find(&requests(&mut c), "PATCH", "/api/notes/a");
}

#[test]
fn dragging_places_it_between_its_neighbours() {
    let mut c = with(vec![note("a", "A", 1.0), note("b", "B", 2.0), note("c", "C", 3.0)]);
    c.shift("c", "b");
    assert_eq!(titles(&c), ["A", "C", "B"]);
    c.drop_note("c");
    assert_eq!(find(&requests(&mut c), "POST", "/api/notes/c/move").3, json!({ "above": "a", "below": "b" }));
    assert_eq!(titles(&c), ["A", "C", "B"]);
}

#[test]
fn a_dead_token_asks_for_the_sign_in_again() {
    let mut c = with(vec![]);
    c.visit(Page::Archive);
    let r = requests(&mut c);
    c.answer(r[0].0, 401, r#"{"error":"Sign in"}"#);
    assert!(!c.connected() && c.turned_out);
    assert_eq!(c.server().unwrap().url, "https://k.example");
}

#[test]
fn what_was_typed_waits_through_a_new_sign_in() {
    let mut c = with(vec![note("a", "Milk", 1.0)]);
    c.open_note("a", false);
    requests(&mut c);
    c.typed("text", "two");
    c.now += 700;
    c.tick();
    let r = requests(&mut c);
    c.answer(find(&r, "PATCH", "/api/notes/a").0, 401, r#"{"error":"Sign in"}"#);
    c.now += 60_000;
    c.tick();
    assert!(requests(&mut c).is_empty());
    c.sign_in("k.example", "a", "b", "", "");
    let r = requests(&mut c);
    c.answer(r[0].0, 200, r#"{"version":"1"}"#);
    let r = requests(&mut c);
    c.answer(find(&r, "POST", "/api/auth/login").0, 200, r#"{"token":"new"}"#);
    c.enter("expressive");
    requests(&mut c);
    c.tick();
    assert_eq!(find(&requests(&mut c), "PATCH", "/api/notes/a").3["text"], "two");
}
