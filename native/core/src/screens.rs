//! What is on each screen, in which order and in which words (`window`), and what pressing it does (`act`). The words are here and nowhere else.
use crate::app::{Core, Deed, Sheet, Swipe, TasksInTags};
use crate::filter::{Filter, Page, Scope, Sort, SORT_BY};
use crate::markdown::{self, linked_notes, markdown};
use crate::note::Note;
use crate::pages::{self, Bin, Editor, Home, Preferences};
use crate::save::State;
use crate::tags::tag_tree;
use serde_json::{json, Value};
use turbo_screens::*;
// the screens' `Swipe` is what a pulled row does; ours is what somebody chose
use turbo_screens::Swipe as Pull;

const APP: &str = "TurboKeep";
const PLACES: &[(&str, &str, Icon, Page)] = &[("home", "Home", Icon::House, Page::Home), ("archive", "Archive", Icon::Archive, Page::Archive), ("bin", "Bin", Icon::Trash2, Page::Bin), ("settings", "Settings", Icon::Settings, Page::Settings)];
const SWIPES: [Swipe; 7] = [Swipe::Nothing, Swipe::Archive, Swipe::Bin, Swipe::Pin, Swipe::Edit, Swipe::Tags, Swipe::Due];
const IN_TAGS: [TasksInTags; 4] = [TasksInTags::Never, TasksInTags::Home, TasksInTags::Archive, TasksInTags::Both];

/// The painter's words, asked for once.
pub fn words() -> Words { Words { line: "Open TurboKeep on your computer: Settings, This app, Pair a phone.".into(), how: ["Open TurboKeep on your computer.", "Go to Settings, then This app, and choose Pair a phone.", "Point this phone at the code it shows."].map(Into::into).into(), ..Words::of(APP) } }

fn heard<T: serde::de::DeserializeOwned>(v: &Value) -> Option<T> { serde_json::from_value(v.clone()).ok() }
/// A link to a note opens it here; any other address is the platform's.
fn pieces(spans: Vec<markdown::Span>) -> Vec<Span> {
    spans.into_iter().map(|s| {
        let to = s.link.as_deref().map(|l| match linked_notes(l).first() { Some(id) => act("open").of(id.as_str()), None => act("go").of(l) });
        Span { text: s.text, bold: s.bold, italic: s.italic, code: s.code, act: to }
    }).collect()
}
fn written(text: &str) -> Vec<Block> {
    use markdown::Block as B;
    markdown(text).into_iter().map(|b| match b {
        B::Heading { level, spans } => Block::Heading { level: level as u8, spans: pieces(spans) },
        B::Paragraph(s) => Block::Paragraph { spans: pieces(s) },
        B::Item { depth, mark, spans, ticked, line } => Block::Item { depth: depth as u8, mark, spans: pieces(spans), ticked, act: ticked.map(|_| act("tick").of(line)) },
        B::Quote(s) => Block::Quote { spans: pieces(s) },
        B::Code(text) => Block::Code { text },
        B::Rule => Block::Rule,
    }).collect()
}
/// "tag.sub" is shown by its last part.
fn leaf(tag: &str) -> &str { tag.rsplit('.').next().unwrap_or(tag) }

impl Core {
    /// Everything there is to see.
    pub fn window(&self) -> Window { self.page_shown().1 }

    /// The same, with the name of its page (pages.rs); the first screen has none, the kit draws it.
    pub fn page_shown(&self) -> (&'static str, Window) {
        let out = !self.connected();
        let (page, key, depth, mut screen): (&'static str, String, usize, Screen) = if out {
            ("", "connect".into(), 0, self.connecting())
        } else if let Some(o) = &self.open {
            (Editor::PAGE, format!("note {}", o.id), 1, self.editor())
        } else {
            match self.page {
                Page::Settings => (Preferences::PAGE, "settings".into(), 0, self.preferences()),
                Page::Bin => (Bin::PAGE, "bin".into(), 0, self.bin_page()),
                p => (Home::PAGE, if p == Page::Home { "home".into() } else { "archive".into() }, 0, self.notes_page()),
            }
        };
        pages::arrange(page, &mut screen);
        if !out { screen.sheet = self.sheet.as_ref().and_then(|s| self.sheet_of(s)); }
        screen.asking = self.pairing.as_ref().map(|p| Asking { ask: Ask { title: format!("Connect to {}?", p.url), text: "Only do this with a code you made yourself.".into(), yes: "Connect".into(), ..Ask::default() }, yes: act("pair_yes"), no: act("back") });
        let tabs = if out { Tabs::none() } else {
            Tabs::new(PLACES.iter().filter(|p| p.3 != Page::Settings).map(|p| Tab { id: p.0.into(), label: p.1.into(), icon: p.2, count: String::new() }).collect(), Icon::Settings, &words())
        };
        let tab = if out { String::new() } else { PLACES.iter().find(|p| p.3 == self.page).map_or("home", |p| p.0).into() };
        (page, Window { key, depth, tab, tabs, screen, running: vec![], again: self.due().map(|d| d.saturating_sub(self.now) as f64) })
    }

    fn connecting(&self) -> Screen {
        let fields = vec![
            field("url", "Server address", "", Typing::Address), field("user", "Username", "", Typing::Words), field("password", "Password", "", Typing::Secret),
            field("cf_id", "Cloudflare Access client id (if you use it)", "", Typing::Words), field("cf_secret", "Cloudflare Access client secret", "", Typing::Secret),
            button("Sign in", act("sign_in")).strong().wide().part(),
        ];
        let failed = self.failure.as_ref();
        let join = Join {
            step: if self.joined { Step::Done } else if self.busy { Step::Working } else if failed.is_some() { Step::Failed } else { Step::Welcome },
            app: APP.into(), line: words().line, how: words().how, icons: vec![Icon::ListChecks, Icon::FileText, Icon::Tag, Icon::Pin],
            why: failed.map(|f| f.why.into()).unwrap_or_else(|| if self.turned_out { "Your sign-in has ended. Connect again.".into() } else { String::new() }),
            fix: failed.map(|f| f.fix.label().into()).unwrap_or_default(),
            help: failed.map(|f| act(match f.fix { crate::pair::Fix::Again => "try_again", crate::pair::Fix::Scan => "scan", crate::pair::Fix::Start => "back" })),
            detail: failed.map(|f| f.detail.clone()).unwrap_or_default(),
            other: fields, scan: act("scan"), code: act("code"), copy: act("copy_detail"), back: act("back"), opened: act("opened"), found: String::new(),
        };
        Screen { title: APP.into(), join: Some(join), ..Screen::default() }
    }

    /// Why a list may be out of date or empty.
    fn state_of<N: PageName>(&self, trouble: N, busy: N) -> Vec<Section> {
        match &self.error {
            Some(e) => vec![named(trouble, "", Set::Bare, vec![text(Tone::Warn, if self.known() { format!("{e}. This is what was here last.") } else { e.clone() })])],
            None if !self.known() => vec![named(busy, "", Set::Bare, vec![Part::Busy { text: "Loading…".into() }])],
            None => vec![],
        }
    }

    fn due_words(&self, iso: &str) -> (String, Mark) {
        let zone = self.zone();
        let Some(day) = crate::due::day(iso, &zone) else { return (String::new(), Mark::None) };
        let away = (day - self.today()).num_days();
        let words = match away { 0 => "Today".into(), 1 => "Tomorrow".into(), -1 => "Yesterday".into(), _ => day.format("%-d %b").to_string() };
        (words, if away < 0 { Mark::Bad } else if away <= 1 { Mark::Warn } else { Mark::None })
    }

    /// What pulling a row does, as chosen in Settings.
    fn pull(&self, n: &Note, chosen: Swipe) -> Option<Pull> {
        let of = n.id.as_str();
        let (icon, word, name, bad, leaves) = match chosen {
            Swipe::Nothing => return None,
            Swipe::Archive if n.archived => (Icon::ArchiveRestore, "Bring back", "swipe_archive", false, true),
            Swipe::Archive => (Icon::Archive, "Archive", "swipe_archive", false, true),
            Swipe::Bin => (Icon::Trash2, "Bin", "bin", true, true),
            Swipe::Pin if n.pinned => (Icon::PinOff, "Unpin", "pin", false, false),
            Swipe::Pin => (Icon::Pin, "Pin", "pin", false, false),
            Swipe::Edit => (Icon::FileText, "Edit", "open", false, false),
            Swipe::Tags => (Icon::Tag, "Tags", "tags", false, false),
            Swipe::Due => (Icon::Calendar, "Due date", "due", false, false),
        };
        Some(Pull { icon, word: word.into(), act: act(name).of(of), bad, leaves })
    }

    fn row(&self, n: &Note) -> Line {
        let of = n.id.as_str();
        let written = n.written_title();
        let rest = n.text.trim();
        let (title, preview) = if written.is_empty() { (rest.lines().next().unwrap_or("").to_string(), rest.lines().skip(1).collect::<Vec<_>>().join(" ")) } else { (written.to_string(), rest.replace('\n', " ")) };
        let tags = n.tags.iter().map(|t| leaf(t)).collect::<Vec<_>>().join(", ");
        let note = [preview.chars().take(120).collect::<String>(), tags].into_iter().filter(|s| !s.is_empty()).collect::<Vec<_>>().join(" · ");
        let (value, mark) = n.due_date.as_deref().map_or((String::new(), Mark::None), |d| self.due_words(d));
        let bin = self.page == Page::Bin;
        let menu = if bin {
            vec![item("Restore", act("restore").of(of)).icon(Icon::Undo2), item("Delete for good", act("delete").of(of).sure("Delete for good?", "It cannot be brought back.", "Delete")).icon(Icon::Trash2).bad()]
        } else {
            let mut m = vec![
                item(if n.pinned { "Unpin" } else { "Pin" }, act("pin").of(of)).icon(if n.pinned { Icon::PinOff } else { Icon::Pin }),
                item("Tags", act("tags").of(of)).icon(Icon::Tag),
                item("Due date", act("due").of(of)).icon(Icon::Calendar),
                item("Copy link", act("link").of(of)).icon(Icon::Link2),
            ];
            if !n.on_list { m.push(item("Send to tasks", act("to_tasks").of(of)).icon(Icon::ListPlus)); }
            m.push(item(if n.archived { "Bring back" } else { "Archive" }, act("done").of(of)).icon(if n.archived { Icon::ArchiveRestore } else { Icon::Archive }).apart());
            m.push(item("Move to the bin", act("bin").of(of)).icon(Icon::Trash2).bad());
            m
        };
        Line {
            id: n.id.clone(), title: if title.is_empty() { "Untitled".into() } else { title }, note, value, mark,
            badge: if n.pinned && !bin { "Pinned".into() } else { String::new() },
            // the box shows while the tick plays. It cannot be pressed apart from its row yet, so ticking is the key at the end
            ticked: self.finishing(of).then_some(true),
            buttons: vec![], keys: if !bin && n.on_list { vec![key(Icon::Check, if n.archived { "Bring back" } else { "Done" }, act("done").of(of))] } else { vec![] },
            swipe_right: (!bin).then(|| self.pull(n, self.settings.swipe_right)).flatten(),
            swipe_left: (!bin).then(|| self.pull(n, self.settings.swipe_left)).flatten(),
            act: Some(act(if bin { "restore_ask" } else { "open" }).of(of)), menu, ..Line::default()
        }
    }

    /// The tags to show one of, in the sheet and in the column of a wide window.
    fn tag_lines(&self) -> Vec<Part> {
        let at = self.filter().tag;
        let mut parts: Vec<Part> = tag_tree(&self.tags, &self.tags, false).iter().map(|t| Line { id: t.tag.title.clone(), title: t.name().into(), note: if t.depth() > 0 { t.tag.title.clone() } else { String::new() }, value: t.total.to_string(), dim: t.tag.retired, mark: if t.tag.title == at { Mark::Accent } else { Mark::None }, act: Some(act("show_tag").of(t.tag.title.as_str())), ..Line::default() }.into()).collect();
        if !at.is_empty() { parts.insert(0, button("Everything", act("show_tag").of("")).part()); }
        if parts.is_empty() { parts.push(Part::Blank { icon: Icon::Tag, text: "No tags yet".into() }); }
        parts
    }

    fn sort_menu(&self, f: &Filter) -> Vec<MenuItem> {
        let now = self.sort(f);
        SORT_BY.iter().map(|by| {
            let here = now == by.first || now == by.other;
            let next = if now == by.first { by.other } else { by.first };
            let words = if now == by.other { by.other_words } else { by.first_words };
            item(if here { format!("{}: {words}", by.label) } else { by.label.to_string() }, act("sort").of(next.key())).lit(here)
        }).collect()
    }

    fn notes_page(&self) -> Screen {
        let f = self.filter();
        let archive = f.page == Page::Archive;
        let title = if !f.tag.is_empty() { leaf(&f.tag).to_string() } else if archive { "Archive".into() } else { "Home".into() };
        let mut s = Screen {
            title,
            find: Some(Find { hint: "Search".into(), clear: "Clear".into(), text: f.q.clone(), turn: 0, live: act("search"), enter: act("search") }),
            places: (!archive && f.tag.is_empty() && f.q.is_empty()).then(|| Places { all: options([("list", "Tasks"), ("all", "All"), ("due", "Due soon")]), at: f.scope.key().into(), go: act("scope") }),
            ..Screen::default()
        };
        s.sections = self.state_of(Home::Trouble, Home::Busy);
        if !archive && f.q.is_empty() && !f.is_due_soon() {
            let hint = if f.tag.is_empty() { "Add a task".to_string() } else { format!("Add to {}", leaf(&f.tag)) };
            // the field's own button shows once it differs from what the core put there; words the core gave back need one of their own
            let field = input(&format!("add{}", self.box_turn), &hint, self.box_text.clone(), Typing::Words);
            let mut parts = vec![Part::Field { field, save: Some(button("Add", act("add")).strong()), live: Some(act("draft")), left: None }];
            if !self.box_text.is_empty() && self.draft == self.box_text { parts.push(button("Add", act("add")).strong().part()); }
            s.sections.push(named(Home::Add, "", Set::Bare, parts));
        }
        let rows: Vec<Part> = self.notes().iter().map(|n| self.row(n).into()).collect();
        if rows.is_empty() && self.known() {
            let words = if !f.q.is_empty() { "Nothing here matches" } else if archive { "Nothing is archived" } else { "Nothing to do" };
            s.sections.push(named(Home::Nothing, "", Set::Bare, vec![Part::Blank { icon: Icon::ListChecks, text: words.into() }]));
        } else if !rows.is_empty() {
            let mut notes = named(Home::Notes, "", Set::Lines, rows);
            if f.can_reorder(self.sort(&f)) { notes.shift = Some(act("shift")); }
            s.sections.push(notes);
        }
        if !self.elsewhere.is_empty() {
            let links = self.elsewhere.iter().map(|(p, n)| { let place = PLACES.iter().find(|x| x.3 == *p).map_or(("home", "Home", Icon::House), |x| (x.0, x.1, x.2)); Link { title: place.1.into(), note: format!("{n} found"), icon: place.2, act: act("elsewhere").of(place.0) } }).collect();
            s.sections.push(named(Home::Elsewhere, "Also found in", Set::Bare, vec![Part::Links { links }]));
        }
        // only wide windows show it; the key and its sheet are there for the others
        s.sections.push(named(Home::TagRail, "Tags", Set::Lines, self.tag_lines()));
        s.tools = vec![
            key(Icon::Search, "Search", act("find")).named(Home::Search),
            key(Icon::Tag, "Tags", act("browse")).lit(!f.tag.is_empty()).named(Home::Tags),
            key(Icon::Calendar, "Due soon", act("scope").of("due")).lit(f.is_due_soon()).named(Home::Due),
            menu_key(Icon::ArrowUpDown, "Sort", self.sort_menu(&f)).named(Home::Sort),
        ];
        s
    }

    fn bin_page(&self) -> Screen {
        let mut s = Screen { title: "Bin".into(), ..Screen::default() };
        s.sections = self.state_of(Bin::Trouble, Bin::Busy);
        let rows: Vec<Part> = self.notes().iter().map(|n| self.row(n).into()).collect();
        if !rows.is_empty() {
            s.tools = vec![key(Icon::Trash2, "Empty the bin", act("empty_bin").sure("Empty the bin?", "Everything in it is deleted for good.", "Empty")).bad().named(Bin::Empty)];
            s.sections.push(named(Bin::Notes, "", Set::Lines, rows));
        } else if self.known() {
            s.sections.push(named(Bin::Nothing, "", Set::Bare, vec![Part::Blank { icon: Icon::Trash2, text: "The bin is empty".into() }]));
        }
        s
    }

    fn editor(&self) -> Screen {
        let mut s = Screen { back: Some(act("back")), ..Screen::default() };
        let Some(n) = self.open.as_ref().and_then(|o| o.note.as_ref()) else {
            s.sections = vec![named(Editor::Busy, "", Set::Bare, vec![Part::Busy { text: "Opening…".into() }])];
            return s;
        };
        let of = n.id.as_str();
        let state = self.state();
        if state == State::Conflict {
            s.sections.push(named(Editor::Conflict, "Changed on another device", Set::Card, vec![
                text(Tone::Warn, "This note was changed somewhere else while you were typing."),
                Part::Buttons { buttons: vec![button("Keep mine", act("keep_mine")).strong(), button("Use theirs", act("use_theirs"))] },
            ]));
        }
        let typed = |id: &str, label: &str, now: &str, kind: Typing, lines: u32, on: &str| Part::Field { field: Input { lines, ..input(id, label, now, kind) }, save: None, live: Some(act(on)), left: None };
        s.sections.push(named(Editor::Title, "", Set::Bare, vec![typed("title", "Title", n.written_title(), Typing::Title, 1, "type_title")]));
        let marked = n.note_type == "markdown";
        let reading = marked && self.open.as_ref().is_some_and(|o| !o.writing);
        let body = if reading { Part::Markdown { blocks: written(&n.text), act: Some(act("write")) } } else { typed("text", "Note", &n.text, Typing::Words, 12, "type_text") };
        s.sections.push(named(Editor::Text, "", Set::Bare, vec![body]));
        s.sections.push(named(Editor::Kind, "", Set::Bare, vec![pick("Kind", options([("plain-text", "Plain text"), ("markdown", "Markdown")]), n.note_type.clone(), act("kind"))]));
        s.sections.push(named(Editor::State, "", Set::Bare, vec![text(Tone::Quiet, state.label())]));
        s.tools = Vec::new();
        if marked && !reading { s.tools.push(key(Icon::FileText, "Read", act("read")).named(Editor::Read)); }
        s.tools.extend([key(Icon::Pin, if n.pinned { "Unpin" } else { "Pin" }, act("pin").of(of)).lit(n.pinned).named(Editor::Pin)]);
        if n.on_list { s.tools.push(key(Icon::Check, if n.archived { "Bring back" } else { "Done" }, act("done").of(of)).named(Editor::Done)); }
        s.tools.push(menu_key(Icon::Ellipsis, "More", vec![
            item("Tags", act("tags").of(of)).icon(Icon::Tag),
            item("Due date", act("due").of(of)).icon(Icon::Calendar),
            item("Copy link", act("link").of(of)).icon(Icon::Link2),
            item("Move to the bin", act("bin").of(of)).icon(Icon::Trash2).bad().apart(),
        ]).named(Editor::More));
        s
    }

    fn preferences(&self) -> Screen {
        let set = &self.settings;
        let swipe = |label: &str, on: Swipe, name: &str| pick(label, options(SWIPES.iter().map(|s| (s.key(), s.label())).collect::<Vec<_>>()), on.key(), act(name));
        let mut sections = Settings {
            look: vec![Part::Appearance { act: "look".into(), search: "Search".into(), add: "New note".into(), title: "Shopping".into(), lines: vec![("Milk".into(), "Today".into()), ("Call the dentist".into(), "Fri".into())], menu: vec!["Pin".into(), "Tags".into(), "Archive".into()] }],
            own: vec![named(Preferences::Items, "Items", Set::Card, vec![
                pick("Tasks with a tag also show under it", options(IN_TAGS.iter().map(|t| (t.key(), t.label())).collect::<Vec<_>>()), set.tasks_in_tags.key(), act("in_tags")),
                swipe("Swiping right", set.swipe_right, "swipe_right"),
                swipe("Swiping left", set.swipe_left, "swipe_left"),
                switch("Notes in a fixed-width font", set.mono_notes, act("mono")),
            ])],
            connection: vec![
                quiet(self.server().map_or(String::new(), |s| format!("Connected to {}", s.url))),
                button("Sign out", act("sign_out").sure("Sign out?", "Your notes stay on the server.", "Sign out")).bad().part(),
            ],
            this_app: vec![quiet("TurboKeep, the native rewrite. Not released.")],
            ..Settings::default()
        }.sections();
        for s in &mut sections {
            s.name = match s.id.as_str() { "settings-look" => Preferences::Look.name(), "settings-connection" => Preferences::Connection.name(), "settings-app" => Preferences::ThisApp.name(), _ => s.name };
        }
        Screen { title: "Settings".into(), sections, ..Screen::default() }
    }

    /// A note as a list has it, or the open one.
    fn note_of(&self, id: &str) -> Option<Note> { self.find(id).or_else(|| self.open.as_ref().and_then(|o| o.note.clone()).filter(|n| n.id == id)) }

    fn sheet_of(&self, sheet: &Sheet) -> Option<turbo_screens::Sheet> {
        let (key, title, parts) = match sheet {
            Sheet::Tags(id) => {
                let n = self.find(id).or_else(|| self.open.as_ref().and_then(|o| o.note.clone()))?;
                let mut parts: Vec<Part> = tag_tree(&self.tags, &self.tags, true).iter().map(|t| {
                    let on = n.tags.contains(&t.tag.title);
                    Line { id: t.tag.title.clone(), title: t.name().into(), note: if t.depth() > 0 { t.tag.title.clone() } else { String::new() }, ticked: Some(on), act: Some(act("tag").of(json!([id, t.tag.title]))), ..Line::default() }.into()
                }).collect();
                parts.push(Part::Field { field: input("new_tag", "New tag", "", Typing::Words), save: Some(button("Add", act("new_tag").of(id.as_str()))), live: None, left: None });
                (format!("tags {id}"), "Tags", parts)
            }
            Sheet::Due(id, month) => {
                let today = self.today();
                let chosen = self.note_of(id).and_then(|n| crate::due::day(n.due_date.as_deref()?, &self.zone())).map_or(String::new(), |d| d.to_string());
                let on = |label: &str, days: u64| button(label, act("set_due").of(json!([id, (today + chrono::Days::new(days)).to_string()])));
                let month = if month.is_empty() { &chosen } else { month };
                let parts = vec![
                    Part::Buttons { buttons: vec![on("Today", 0), on("Tomorrow", 1), on("In a week", 7)] },
                    calendar(month.get(..7).unwrap_or(""), &chosen, &today.to_string(), &act("turn"), &act("pick_due")),
                    button("No due date", act("set_due").of(json!([id, null]))).part(),
                ];
                (format!("due {id}"), "Due date", parts)
            }
            Sheet::Browse => {
                let parts = self.tag_lines();
                ("browse".into(), "Tags", parts)
            }
        };
        Some(turbo_screens::Sheet { key, title: title.into(), button: None, parts, foot: vec![], close: act("back") })
    }

    /// What the painter sends back. `fields`: the text of every field in sight. `id`: a new random one, for what the press may make.
    pub fn act(&mut self, name: &str, of: &Value, value: &Value, fields: &Value, id: &str) {
        let text = |k: &str| fields[k].as_str().unwrap_or("").to_string();
        let said_value = value.as_str().unwrap_or("").to_string();
        let target = of.as_str().unwrap_or("").to_string();
        let note = self.note_of(&target);
        match (name, note) {
            ("open", _) => self.open_note(&target, false),
            ("go", _) => self.push(Deed::Open(target)),
            ("write", _) => if let Some(o) = &mut self.open { o.writing = true; },
            ("read", _) => if let Some(o) = &mut self.open { o.writing = false; },
            ("tick", _) => {
                let text = self.open.as_ref().and_then(|o| o.note.as_ref()).zip(of.as_u64()).and_then(|(n, l)| markdown::tick(&n.text, l as usize));
                if let Some(t) = text { self.typed("text", &t); }
            }
            ("pin", Some(n)) => self.pin(&n),
            ("done", Some(n)) => self.toggle_done(&n),
            ("bin", Some(n)) => self.bin(&n),
            ("shift", _) => if let (Some(moved), Some(passed)) = (value["id"].as_str(), value["passed"].as_str()) { self.shift(moved, passed); self.drop_note(moved); },
            ("swipe_archive", Some(n)) => if n.archived { self.toggle_done(&n) } else { self.finish(&n.id) },
            ("restore", Some(n)) => self.restore(&n),
            ("restore_ask", Some(n)) => self.say(format!("“{}” is in the bin. Restore it from its menu.", n.name())),
            ("to_tasks", Some(n)) => self.to_tasks(&n),
            ("delete", _) => self.delete_forever(&target),
            ("empty_bin", _) => self.empty_bin(),
            ("link", _) => self.copy_link(&target),
            ("tags", _) => self.sheet = Some(Sheet::Tags(target)),
            ("due", _) => self.sheet = Some(Sheet::Due(target, String::new())),
            ("turn", _) => if let Some(Sheet::Due(_, month)) = &mut self.sheet { *month = target; },
            ("browse", _) => self.sheet = Some(Sheet::Browse),
            ("tag", _) => {
                let (at, tag) = (of[0].as_str().unwrap_or(""), of[1].as_str().unwrap_or("").to_string());
                if let Some(n) = self.find(at).or_else(|| self.open.as_ref().and_then(|o| o.note.clone())) {
                    let mut tags = n.tags.clone();
                    match tags.iter().position(|t| *t == tag) { Some(i) => { tags.remove(i); } None => tags.push(tag) }
                    self.set_tags(&n, tags, false);
                }
            }
            ("new_tag", Some(n)) => {
                let tag = crate::tags::clean_tag(&text("new_tag"));
                if !tag.is_empty() && !n.tags.contains(&tag) { let mut tags = n.tags.clone(); tags.push(tag); self.set_tags(&n, tags, false); }
            }
            ("set_due", _) => {
                if let Some(n) = of[0].as_str().and_then(|i| self.note_of(i)) { self.set_due(&n, of[1].as_str()); self.sheet = None; }
            }
            ("pick_due", _) => if let Some(Sheet::Due(at, _)) = self.sheet.clone() {
                if let Some(n) = self.note_of(&at) { self.set_due(&n, Some(&target)); self.sheet = None; }
            },
            ("show_tag", _) => { self.sheet = None; let f = Filter { tag: target, q: String::new(), ..self.filter() }; self.show(f); }
            ("tab", _) => if let Some(p) = PLACES.iter().find(|p| p.0 == said_value) { self.visit(p.3); },
            ("elsewhere", _) => if let Some(p) = PLACES.iter().find(|p| p.0 == target) { let q = self.filter().q; self.visit(p.3); self.search(&q); },
            ("scope", _) => {
                let chosen = if said_value.is_empty() { target } else { said_value };
                let scope = [Scope::Tasks, Scope::All, Scope::Due].into_iter().find(|s| s.key() == chosen).unwrap_or_default();
                let f = Filter { scope, tag: String::new(), q: String::new(), ..self.filter() };
                self.show(f);
            }
            ("sort", _) => if let Some(s) = Sort::of(&target) { let f = self.filter(); self.choose_sort(&f, s); },
            ("search", _) => self.search(&said_value),
            ("draft", _) => self.type_draft(id, &said_value),
            ("add", _) => { let typed = text(&format!("add{}", self.box_turn)); if !typed.is_empty() { self.draft = typed; } self.add(id, vec![]); }
            ("type_title", _) => self.typed("title", &said_value),
            ("type_text", _) => self.typed("text", &said_value),
            // changing what it is does not take the keyboard away
            ("kind", _) => { if let Some(o) = &mut self.open { o.writing = true; } self.typed("noteType", &said_value); }
            ("keep_mine", _) => self.keep_mine(),
            ("use_theirs", _) => self.use_theirs(),
            ("scan", _) => self.push(Deed::Scan),
            ("code", _) => { let code = if said_value.is_empty() { text("code") } else { said_value }; self.scanned(&code); }
            ("sign_in", _) => self.sign_in(&text("url"), &text("user"), &text("password"), &text("cf_id"), &text("cf_secret")),
            ("pair_yes", _) => if let Some(p) = self.pairing.clone() { self.pair(p); },
            ("try_again", _) => self.try_again(),
            ("copy_detail", _) => if let Some(f) = &self.failure { let d = f.detail.clone(); self.push(Deed::Copy(d)); },
            ("opened", _) => { let shown = if said_value.is_empty() { "expressive".to_string() } else { said_value }; self.enter(&shown); }
            ("sign_out", _) => self.sign_out(),
            ("back", _) => if !self.back() { self.push(Deed::Leave); },
            ("undo", _) => self.undo(),
            ("look", _) => {
                match target.as_str() {
                    "style" => self.settings.style = said_value,
                    "palette" => self.settings.palette = said_value,
                    "follow" => self.settings.follow = value.as_bool().unwrap_or(true),
                    _ => return,
                }
                self.keep_settings();
            }
            ("in_tags", _) => if let Some(t) = heard(value) { self.settings.tasks_in_tags = t; self.keep_settings(); },
            ("swipe_right", _) => if let Some(s) = heard(value) { self.settings.swipe_right = s; self.keep_settings(); },
            ("swipe_left", _) => if let Some(s) = heard(value) { self.settings.swipe_left = s; self.keep_settings(); },
            ("mono", _) => { self.settings.mono_notes = value.as_bool().unwrap_or(false); self.keep_settings(); }
            _ => {}
        }
    }
}
