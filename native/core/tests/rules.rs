//! The phone's `ModelTest`, case for case (saving and the kept notes come with the state).

use base64::Engine;
use chrono::{NaiveDate, Utc};
use keep_core::due::due_soon;
use keep_core::filter::*;
use keep_core::markdown::*;
use keep_core::note::*;
use keep_core::pair::*;
use keep_core::tags::*;

fn code(json: &str) -> String { format!("KEEP1-{}", base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(json)) }
fn day() -> NaiveDate { NaiveDate::from_ymd_opt(2026, 1, 10).unwrap() }
fn note(id: &str) -> Note { Note { id: id.into(), ..Note::default() } }
fn ids(l: &[Note]) -> String { l.iter().map(|n| n.id.clone()).collect() }

#[test]
fn pair_codes() {
    let c = code(r#"{"u":"https://keep.example.com/","t":"tk_a","i":"id","s":"sec"}"#);
    let want = Pairing { url: "https://keep.example.com".into(), token: "tk_a".into(), cf_id: "id".into(), cf_secret: "sec".into() };
    assert_eq!(read_pair_code(&format!(" {}\n{} ", &c[..12], &c[12..])), Some(want.clone()));
    assert_eq!(read_pair_code(&format!("turbokeep://pair?code={c}")), Some(want));
    assert_eq!(read_pair_code(&c.replace("KEEP1-", "CUR1-")), None);
    assert_eq!(read_pair_code("KEEP1-not base64"), None);
}

#[test]
fn a_bad_code_says_what_is_wrong_with_it() {
    let c = code(r#"{"u":"http://10.0.0.2:47901","t":"tk_a"}"#);
    assert_eq!(code_problem(&c), None);
    assert_eq!(code_problem(&c[..c.len() - 9]), Some("Part of this code is missing. Copy all of it."));
    assert_eq!(code_problem("https://example.com"), Some("This isn't a TurboKeep code. They start with KEEP1."));
}

#[test]
fn a_failure_is_said_in_plain_words() {
    for c in [true, false] {
        for status in [0, 401, 403, 429, 500, 502] {
            let f = failure_of(status, "Cloudflare Access: the service token is wrong", c);
            for hard in ["token", "server", "cloudflare", "address"] { assert!(!f.why.to_lowercase().contains(hard), "{status}: {}", f.why); }
            assert_eq!(f.detail, "Cloudflare Access: the service token is wrong");
        }
    }
    assert_eq!(failure_of(401, "no", true).fix, Fix::Scan);
    assert_eq!(failure_of(401, "no", false).fix, Fix::Start);
    assert_eq!(failure_of(0, "no", true).fix, Fix::Again);
}

#[test]
fn filters_ask_for_what_the_web_asks_for() {
    let q = |f: Filter| f.query(false).into_iter().map(|(k, v)| format!("{k}={v}")).collect::<Vec<_>>().join("&");
    assert_eq!(q(Filter::default()), "excerpt=1&list=1");
    assert_eq!(q(Filter { tag: "work".into(), ..Filter::default() }), "excerpt=1&tag=work&list=0");
    assert_eq!(Filter { tag: "work".into(), ..Filter::default() }.query(true).len(), 2);
    assert_eq!(q(Filter { page: Page::Archive, q: "milk".into(), ..Filter::default() }), "excerpt=1&view=archived&q=milk");
    assert_eq!(q(Filter { page: Page::Bin, ..Filter::default() }), "excerpt=1&view=trashed");
}

#[test]
fn a_tag_holds_notes_sent_to_it_and_its_sub_tags() {
    let f = Filter { tag: "work".into(), ..Filter::default() };
    let n = |on_list, tag: &str| Note { on_list, tags: vec![tag.into()], ..note("a") };
    assert!(f.matches(&n(false, "work.reports"), false));
    assert!(!f.matches(&n(true, "work"), false));
    assert!(f.matches(&n(true, "work"), true));
    assert!(!f.matches(&n(false, "workshop"), false));
}

#[test]
fn the_tag_tree_has_parents_counts_and_colours() {
    let t = |title: &str, count, color: &str| Tag { title: title.into(), count, color: color.into(), ..Tag::default() };
    let tags = [t("work.reports", 2, ""), t("home", 1, "ff0000"), t("home.garden", 3, ""), t("empty", 0, "")];
    let tree = tag_tree(&tags, &tags, false);
    assert_eq!(tree.iter().map(|x| (x.tag.title.as_str(), x.total)).collect::<Vec<_>>(), [("home", 4), ("home.garden", 3), ("work", 2), ("work.reports", 2)]);
    assert_eq!(tree.iter().map(|x| x.implied).collect::<Vec<_>>(), [false, false, true, false]);
    assert_eq!(color_of(&tags, "home.garden"), "ff0000");
    assert_eq!(tag_tree(&tags, &tags, true).len(), 5);
    assert_eq!(clean_tag(" .work . reports. "), "work.reports");
}

#[test]
fn markdown_blocks_and_links() {
    let b = markdown("# Title\n\nSome **bold** and `code`,\nsame paragraph.\n- one\n  - two\n1. three\n\n> quoted\n\n---\n```\n**raw**\n```\n[ok](https://a.b/c) [no](javascript:alert(1))");
    let kinds: Vec<&str> = b.iter().map(|b| match b { Block::Heading { .. } => "H", Block::Paragraph(_) => "P", Block::Item { .. } => "I", Block::Quote(_) => "Q", Block::Rule => "R", Block::Code(_) => "C" }).collect();
    assert_eq!(kinds.concat(), "HPIIIQRCP");
    let Block::Paragraph(p) = &b[1] else { panic!() };
    assert_eq!(p.iter().map(|s| s.text.as_str()).collect::<Vec<_>>(), ["Some ", "bold", " and ", "code", ",\nsame paragraph."]);
    assert!(p[1].bold && p[3].code);
    assert_eq!(b.iter().filter_map(|b| match b { Block::Item { depth, .. } => Some(*depth), _ => None }).collect::<Vec<_>>(), [0, 1, 0]);
    assert_eq!(b[7], Block::Code("**raw**".into()));
    let Block::Paragraph(l) = &b[8] else { panic!() };
    assert_eq!(l.iter().filter(|s| s.text == "ok" || s.text == "no").map(|s| s.link.as_deref()).collect::<Vec<_>>(), [Some("https://a.b/c"), None]);
    assert_eq!(first_line("\n- Buy **milk**", true), "Buy milk");
    assert_eq!(linked_notes("see /home/0A1B2C3D-0000-4000-8000-000000000000 and /home/0a1b2c3d-0000-4000-8000-000000000000").len(), 1);
}

#[test]
fn due_soon_keeps_the_whole_frame_of_the_fifth() {
    let l: Vec<Note> = [9, 11, 12, 13, 14, 15, 17, 25].iter().map(|d| Note { due_date: Some(format!("2026-01-{d:02}T12:00:00.000Z")), ..note(&format!("{d},")) }).collect();
    assert_eq!(ids(&due_soon(&l, day(), &Utc)), "9,11,12,13,14,15,17,");
}

#[test]
fn every_order_can_be_turned_round() {
    let n = |id: &str, due: Option<&str>, updated: &str, pinned| Note { title: id.into(), due_date: due.map(Into::into), updated_at: updated.into(), pinned, ..note(id) };
    let l = [n("b", Some("2026-02-01"), "3", false), n("a", None, "2", false), n("c", Some("2026-05-01"), "1", false), n("z", None, "0", true)];
    let t = |l: &[Note], s| ids(&Filter::default().order(l, s, day(), &Utc));
    assert_eq!([Sort::Title, Sort::TitleBack, Sort::Due, Sort::DueLast, Sort::Stale].map(|s| t(&l, s)), ["zabc", "zcba", "zbca", "zcba", "zcab"]);
    // your own order the other way round: what is pinned stays on top, and it can still be dragged
    let mine = [("a", 1.0, false), ("b", 2.0, false), ("z", 9.0, true)].map(|(id, position, pinned)| Note { position, pinned, ..note(id) });
    assert_eq!((t(&mine, Sort::Manual), t(&mine, Sort::ManualBack)), ("zab".to_string(), "zba".to_string()));
    assert!(Filter::default().can_reorder(Sort::ManualBack));
    for s in Sort::ALL { assert!(SORT_BY.iter().any(|b| b.first == s || b.other == s)); assert_eq!(Sort::of(s.key()), Some(s)); }
}

#[test]
fn small_rules() {
    assert_eq!(position_between(Some(1.0), Some(2.0)), Some(1.5));
    assert_eq!(position_between(Some(1.0), Some(1.00000001)), None);
    assert_eq!(title_overflow("short", "", "date"), None);
    let long = "x".repeat(151);
    assert_eq!(title_overflow(&long, "t", "date"), Some(("date".into(), format!("{long}\n\nt"))));
    assert_eq!(Note { text: "\n first \nsecond".into(), ..note("a") }.name(), "first ");
}

#[test]
fn a_checklist_line_is_ticked_where_it_stands() {
    let text = "Shop\n- [ ] milk\n  - [x] eggs\n- [link](https://a.b)";
    let items: Vec<_> = markdown(text).into_iter().filter_map(|b| match b { Block::Item { ticked, line, .. } => Some((ticked, line)), _ => None }).collect();
    assert_eq!(items, [(Some(false), 1), (Some(true), 2), (None, 3)]);
    assert_eq!(tick(text, 1).unwrap(), "Shop\n- [x] milk\n  - [x] eggs\n- [link](https://a.b)");
    assert_eq!(tick(text, 2).unwrap(), "Shop\n- [ ] milk\n  - [ ] eggs\n- [link](https://a.b)");
    assert!(tick(text, 0).is_none() && tick(text, 3).is_none());
}
