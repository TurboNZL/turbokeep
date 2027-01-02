//! The pages, as a painter gets them: every name has its place, and pressing what is there does what it says.
use keep_core::app::{Core, Deed};
use keep_core::pages::{Bin, Editor, Home, Preferences, LAYOUTS};
use keep_core::screens::words;
use serde_json::{json, Value};
use std::collections::{BTreeMap, BTreeSet};
use turbo_screens::*;

fn answer(c: &mut Core, path: &str, body: Value) {
    let id = c.take_deeds().into_iter().find_map(|d| match d { Deed::Request { id, request } if request.url.contains(path) => Some(id), _ => None }).unwrap_or_else(|| panic!("no request for {path}"));
    c.answer(id, 200, &body.to_string());
}
fn signed_in() -> Core {
    let mut c = Core::default();
    c.now = 1_800_000_000_000;
    c.start(&BTreeMap::from([("server".to_string(), json!({ "url": "https://k.example", "token": "t" }))]));
    answer(&mut c, "/api/notes?", json!([{ "id": "a", "title": "Milk", "text": "two pints", "onList": true, "updatedAt": "u1", "tags": ["home.shop"], "dueDate": "2027-01-15T12:00:00.000Z" }]));
    c
}
fn press(c: &mut Core, name: &str, of: Value, value: Value) { c.act(name, &of, &value, &json!({}), "new"); }

#[test]
fn the_layouts_place_every_name() {
    let faults: Vec<String> = [LAYOUTS[0].faults::<Home>(), LAYOUTS[1].faults::<Bin>(), LAYOUTS[2].faults::<Editor>(), LAYOUTS[3].faults::<Preferences>()].concat();
    assert_eq!(faults, Vec::<String>::new());
}

#[test]
fn nothing_is_described_without_a_name() {
    let mut c = signed_in();
    let mut bad = Vec::new();
    let mut seen = BTreeSet::new();
    let mut look = |c: &Core| {
        let (page, w) = c.page_shown();
        seen.extend(names_on(&w.screen));
        match page { "Home" => bad.extend(unnamed::<Home>(&w.screen)), "Bin" => bad.extend(unnamed::<Bin>(&w.screen)), "Editor" => bad.extend(unnamed::<Editor>(&w.screen)), "Preferences" => bad.extend(unnamed::<Preferences>(&w.screen)), _ => {} }
    };
    look(&c);
    press(&mut c, "open", json!("a"), Value::Null);
    look(&c);
    press(&mut c, "back", Value::Null, Value::Null);
    for tab in ["archive", "bin", "settings"] { press(&mut c, "tab", Value::Null, json!(tab)); look(&c); }
    assert_eq!(bad, Vec::<String>::new());
    for n in ["Add", "Notes", "Title", "Text", "Pin", "Done", "More", "Look", "Items", "Connection", "ThisApp"] { assert!(seen.contains(n), "{n} was on no screen"); }
}

#[test]
fn the_first_screen_has_no_dock_and_the_code_field_connects() {
    let mut c = Core::default();
    c.start(&BTreeMap::new());
    let w = c.window();
    assert!(w.tabs.is_empty() && w.screen.join.is_some());
    press(&mut c, "code", Value::Null, json!("nonsense"));
    assert_eq!(c.window().screen.join.unwrap().step, Step::Failed);
    assert_eq!(words().how.len(), 3);
}

#[test]
fn a_rows_menu_and_the_sheets_change_the_note() {
    let mut c = signed_in();
    let w = c.window();
    assert_eq!(w.tabs.iter().map(|t| t.id.as_str()).collect::<Vec<_>>(), ["home", "archive", "bin", "settings"]);
    press(&mut c, "tags", json!("a"), Value::Null);
    assert_eq!(c.window().screen.sheet.unwrap().title, "Tags");
    c.take_deeds();
    press(&mut c, "set_due", json!(["a", "2027-02-01"]), Value::Null);
    let sent = c.take_deeds().into_iter().find_map(|d| match d { Deed::Request { request, .. } => request.body, _ => None }).unwrap();
    assert_eq!(sent, r#"{"dueDate":"2027-02-01T12:00:00.000Z"}"#);
    assert!(c.window().screen.sheet.is_none());
}

#[test]
fn a_markdown_note_is_read_until_pressed_and_its_boxes_tick() {
    let mut c = signed_in();
    press(&mut c, "open", json!("a"), Value::Null);
    press(&mut c, "kind", Value::Null, json!("markdown"));
    press(&mut c, "type_text", Value::Null, json!("- [ ] milk"));
    let body = |c: &Core| c.window().screen.sections.into_iter().find(|s| s.name == "Text").unwrap().parts.remove(0);
    assert!(matches!(body(&c), Part::Field { .. }));
    press(&mut c, "read", Value::Null, Value::Null);
    let Part::Markdown { blocks, .. } = body(&c) else { panic!("not the written page") };
    let Block::Item { act: Some(a), ticked, .. } = &blocks[0] else { panic!("no box") };
    assert_eq!(*ticked, Some(false));
    press(&mut c, "tick", a.of.clone(), Value::Null);
    assert_eq!(c.open.as_ref().unwrap().note.as_ref().unwrap().text, "- [x] milk");
}

#[test]
fn pulling_a_row_does_what_was_chosen() {
    let mut c = signed_in();
    let row = |c: &Core| c.window().screen.sections.into_iter().find(|s| s.name == "Notes").map(|mut s| s.parts.remove(0));
    let Some(Part::Line(l)) = row(&c) else { panic!("no row") };
    let (right, left) = (l.swipe_right.unwrap(), l.swipe_left.unwrap());
    assert_eq!((right.word.as_str(), right.leaves, left.word.as_str(), left.bad), ("Archive", true, "Bin", true));
    press(&mut c, &right.act.act, right.act.of.clone(), Value::Null);
    assert!(row(&c).is_none());
    press(&mut c, "swipe_right", Value::Null, json!("nothing"));
    c.undo();
    let Some(Part::Line(l)) = row(&c) else { panic!("not back") };
    assert!(l.swipe_right.is_none());
}

#[test]
fn a_dragged_row_moves_only_in_your_own_order() {
    let mut c = signed_in();
    let shift = |c: &Core| c.window().screen.sections.into_iter().find(|s| s.name == "Notes").unwrap().shift;
    assert_eq!(shift(&c).unwrap().act, "shift");
    c.draft = "Eggs".into();
    c.add("b", vec![]);
    c.take_deeds();
    press(&mut c, "shift", Value::Null, json!({ "id": "b", "passed": "a" }));
    let sent = c.take_deeds().into_iter().find_map(|d| match d { Deed::Request { request, .. } if request.url.ends_with("/api/notes/b/move") => request.body, _ => None }).unwrap();
    assert_eq!(serde_json::from_str::<Value>(&sent).unwrap(), json!({ "above": "a", "below": null }));
    press(&mut c, "sort", json!("title"), Value::Null);
    assert!(shift(&c).is_none());
}

#[test]
fn a_due_date_is_picked_from_a_month_as_noon_where_one_is() {
    let mut c = signed_in();
    c.offset = 780;
    press(&mut c, "due", json!("a"), Value::Null);
    let month = |c: &Core| c.window().screen.sheet.unwrap().parts.into_iter().find_map(|p| match p { Part::Calendar { title, days, later, .. } => Some((title, days, later)), _ => None }).unwrap();
    let (title, days, later) = month(&c);
    assert_eq!(title, "January 2027");
    assert_eq!(days.iter().find(|d| d.on).unwrap().label, "16");
    press(&mut c, &later.act, later.of.clone(), Value::Null);
    let (title, days, _) = month(&c);
    assert_eq!(title, "February 2027");
    let pick = days.iter().find(|d| d.label == "14").unwrap().act.clone().unwrap();
    c.take_deeds();
    press(&mut c, &pick.act, pick.of, Value::Null);
    let sent = c.take_deeds().into_iter().find_map(|d| match d { Deed::Request { request, .. } => request.body, _ => None }).unwrap();
    assert_eq!(sent, r#"{"dueDate":"2027-02-13T23:00:00.000Z"}"#);
    assert!(c.window().screen.sheet.is_none());
}

#[test]
fn the_tags_stand_in_a_column_of_their_own() {
    let mut c = signed_in();
    answer(&mut c, "/api/tags", json!([{ "title": "home", "count": 2 }]));
    let w = c.window();
    let rail = w.screen.sections.iter().find(|s| s.name == "TagRail").unwrap();
    assert_eq!(rail.area, Area::Rail);
    let Part::Line(l) = &rail.parts[0] else { panic!("no tag") };
    assert_eq!((l.title.as_str(), l.value.as_str()), ("home", "2"));
}

#[test]
fn a_host_talks_to_it_in_json() {
    let mut c = Core::default();
    let say = |c: &mut Core, name: &str, args: Value| -> Value { serde_json::from_str(&c.call(name, &args.to_string())).unwrap() };
    assert_eq!(say(&mut c, "hello", json!({}))["look"]["palette"], "purple");
    say(&mut c, "start", json!({ "now": 1_800_000_000_000u64, "offset": 0, "kept": { "server": { "url": "https://k.example", "token": "t" } } }));
    assert_eq!(say(&mut c, "screen", json!({}))["tab"], "home");
    let back = say(&mut c, "act", json!({ "act": "back" }));
    assert_eq!(back["deeds"][0]["do"], "leave");
    assert!(say(&mut c, "code", json!({ "text": "x" }))["wrong"].is_string());
}

#[test]
fn the_add_box_keeps_its_button_while_typing_and_gets_the_words_back() {
    let mut c = signed_in();
    let field = |c: &Core| { let s = c.window().screen.sections.into_iter().find(|s| s.name == "Add").unwrap(); let n = s.parts.len(); let Part::Field { field, save, .. } = s.parts.into_iter().next().unwrap() else { panic!() }; (field.id, field.text, save.is_some(), n) };
    let (id, ..) = field(&c);
    press(&mut c, "draft", Value::Null, json!("Eggs"));
    // the same box, still empty as far as the core put anything there: what was typed differs, so the button shows
    assert_eq!(field(&c), (id.clone(), String::new(), true, 1));
    c.take_deeds();
    press(&mut c, "add", Value::Null, Value::Null);
    let (next, text, ..) = field(&c);
    assert!(next != id && text.is_empty());
    let sent = c.take_deeds().into_iter().find_map(|d| match d { Deed::Request { id, request } if request.method == "POST" => Some(id), _ => None }).unwrap();
    c.answer(sent, 0, "");
    assert_eq!((field(&c).1, field(&c).3), ("Eggs".into(), 2));
}

#[test]
fn a_tasks_box_ticks_it_and_a_markdown_preview_has_no_marks() {
    let mut c = signed_in();
    let row = |c: &Core| { let s = c.window().screen.sections.into_iter().find(|s| s.name == "Notes").unwrap(); let Part::Line(l) = s.parts.into_iter().next().unwrap() else { panic!() }; l };
    let l = row(&c);
    assert_eq!((l.ticked, l.tick.as_ref().unwrap().act.as_str(), l.act.unwrap().act.as_str()), (Some(false), "done", "open"));
    assert!(l.keys.is_empty());
    assert_eq!(keep_core::markdown::plain_text("## Bags\n\n- [ ] torch\nSee **the shed**."), "Bags\ntorch\nSee the shed.");
    press(&mut c, "done", json!("a"), Value::Null);
    assert_eq!(row(&c).ticked, Some(true));
}
