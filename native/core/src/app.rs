//! The app's state and what using it does: ported from the phone's `ui/Store.kt`. It never touches the network, the disk or the clock: the host says what happened
//! and what time it is, and does the deeds it is given (`take_deeds`). Pages read the state and call these; nothing is drawn here.
//!
//! A change shows at once and is sent; when it fails it is taken back. Typing is saved by a `Saver` that outlives the closing of its note.

use crate::api::{enc, ApiError, Request, Server};
use crate::filter::{Filter, Page, Scope, Sort};
use crate::note::{position_between, title_overflow, Note, EXCERPT};
use crate::pair::{code_problem, failure_of, read_pair_code, Failure, Fix, Pairing};
use crate::save::{Saver, Send, State};
use crate::tags::Tag;
use crate::whole::Whole;
use chrono::{DateTime, FixedOffset, SecondsFormat, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::{BTreeMap, BTreeSet, VecDeque};

/// A phone's add box: longer than this and it becomes an item with its editor open.
pub const LONG_ADD: usize = 80;
const TICKING: u64 = 460;
/// How many whole notes are fetched ahead at once, and of one list.
const AHEAD_AT_ONCE: usize = 3;
const AHEAD: usize = 120;

#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Swipe { Nothing, Archive, Bin, Pin, Edit, Tags, Due }
impl Swipe {
    /// As it is written down.
    pub fn key(self) -> &'static str { match self { Swipe::Nothing => "nothing", Swipe::Archive => "archive", Swipe::Bin => "bin", Swipe::Pin => "pin", Swipe::Edit => "edit", Swipe::Tags => "tags", Swipe::Due => "due" } }
    pub fn label(self) -> &'static str { match self { Swipe::Nothing => "Nothing", Swipe::Archive => "Archive", Swipe::Bin => "Move to the bin", Swipe::Pin => "Pin", Swipe::Edit => "Edit", Swipe::Tags => "Tags", Swipe::Due => "Due date" } }
}

/// Where tasks that carry a tag also show under it (Settings > Items).
#[derive(Clone, Copy, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum TasksInTags { #[default] Never, Home, Archive, Both }
impl TasksInTags {
    pub fn key(self) -> &'static str { match self { TasksInTags::Never => "never", TasksInTags::Home => "home", TasksInTags::Archive => "archive", TasksInTags::Both => "both" } }
    pub fn label(self) -> &'static str { match self { TasksInTags::Never => "Nowhere (only notes sent to the tag)", TasksInTags::Home => "Just Home", TasksInTags::Archive => "Just the Archive", TasksInTags::Both => "Home and the Archive" } }
    pub fn on(self, p: Page) -> bool { self == TasksInTags::Both || (self == TasksInTags::Home && p == Page::Home) || (self == TasksInTags::Archive && p == Page::Archive) }
}

/// What is chosen on this device and kept.
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Settings {
    /// Empty until somebody chooses: the painter's first look, following the device.
    pub style: String, pub palette: String, pub follow: bool,
    pub tasks_in_tags: TasksInTags, pub swipe_right: Swipe, pub swipe_left: Swipe, pub mono_notes: bool,
    /// Each page and tab remembers its own order: `Filter::sort_key` to `Sort::key`.
    pub sorts: BTreeMap<String, String>,
}
impl Default for Settings {
    fn default() -> Self { Settings { style: String::new(), palette: String::new(), follow: true, tasks_in_tags: TasksInTags::Never, swipe_right: Swipe::Archive, swipe_left: Swipe::Bin, mono_notes: false, sorts: BTreeMap::new() } }
}

/// What slid up over the page.
#[derive(Clone, Debug, PartialEq)]
pub enum Sheet { Tags(String), /** the note, and the month on show ("2027-02"; empty: the one of its date, or this one) */ Due(String, String), Browse }

/// What only the host can do.
#[derive(Clone, Debug, PartialEq)]
pub enum Deed {
    /// Send it and give the status (0: no answer) and the body to `answer`. Redirects are not followed.
    Request { id: u64, request: Request },
    /// Write `value` down under `key`, or forget it when there is none. All that is kept comes back to `start`.
    Keep { key: String, value: Option<Value> },
    Copy(String),
    /// Read a square code with the camera and give its text to `scanned`.
    Scan,
    /// Show a web or mail address in whatever opens those.
    Open(String),
    /// The lists changed: widgets and anything like them are out of date.
    Widgets,
    /// The line at the bottom, for `ms`. With `undo`, pressing it there calls `undo`.
    Say { text: String, undo: bool, ms: u64 },
    /// Nothing is left to go back to.
    Leave,
}

/// What the line at the bottom can undo.
#[derive(Clone, Debug, PartialEq)]
pub enum Undo { Change { note: Box<Note>, patch: Value }, Draft(String) }
#[derive(Clone, Debug, PartialEq)]
pub struct Notice { pub text: String, pub undo: Option<Undo>, until: u64 }

/// The open note. `note` follows what is typed; it is missing until there is something to show.
#[derive(Clone, Debug)]
pub struct Open { pub id: String, pub pick_tags: bool, pub focus: bool, pub note: Option<Note>, /** a Markdown note is read until somebody presses it */ pub writing: bool }

enum Job {
    List { filter: Filter, key: String },
    Tags { archived: bool },
    Elsewhere { page: Page, q: String },
    Ahead,
    Warm,
    Opened { id: String, from: Option<String> },
    Change { was: Box<Note>, tags: bool },
    Create { shown: String, typed: String, sent_to: Vec<String> },
    Grow { typed: String },
    Save { id: String },
    Move,
    Delete { id: String },
    EmptyBin,
    Health(Join),
    Me(Join),
    Login(Join),
}

/// A connection being tried.
#[derive(Clone)]
struct Join { server: Server, code: bool, login: Option<(String, String)> }

#[derive(Default)]
pub struct Core {
    /// Milliseconds since 1970, and minutes east of UTC: set by the host before anything else.
    pub now: u64, pub offset: i32,
    server: Option<Server>,
    pub settings: Settings,
    pub page: Page,
    filters: Vec<Filter>,
    lists: BTreeMap<String, Vec<Note>>,
    loaded: BTreeSet<String>,
    /// A list while something is dragged through it: the ids in the order on screen.
    dragged: Option<Vec<String>>,
    pub tags: Vec<Tag>,
    pub archived_tags: Vec<Tag>,
    /// How many results a search has on the other pages.
    pub elsewhere: Vec<(Page, usize)>,
    pub error: Option<String>,
    pub open: Option<Open>,
    pub sheet: Option<Sheet>,
    /// One for every note that still has something to send, and the open one.
    savers: BTreeMap<String, Saver>,
    whole: Whole,
    pub notice: Option<Notice>,
    /// Ticked off, still on screen while the tick plays.
    finishing: Vec<(String, u64)>,
    widgets_due: Option<u64>,
    /// What is typed in the add box. `ask_focus` goes up to ask the box to take the keyboard.
    pub draft: String, pub ask_focus: u32,
    /// What the core last put in the add box, and how often it has: a painter keeps what is typed until this goes up.
    pub(crate) box_text: String, pub(crate) box_turn: u32,
    growing: bool,
    /// Connecting: under way, why it did not work, and success shown before the app opens.
    pub busy: bool, pub failure: Option<Failure>, pub joined: bool,
    /// This device had a connection and the server ended it.
    pub turned_out: bool,
    /// A pairing code that came in as a link, waiting for a yes.
    pub pairing: Option<Pairing>,
    connected: bool,
    again: Option<Join>,
    jobs: BTreeMap<u64, Job>,
    next: u64,
    ahead: VecDeque<String>,
    deeds: Vec<Deed>,
}

fn short(n: &Note) -> Note {
    // the server counts as JavaScript does
    let mut units = 0;
    let text = n.text.chars().take_while(|c| { units += c.len_utf16(); units <= EXCERPT }).collect();
    Note { text, ..n.clone() }
}

/// The note with a patch's fields over it.
fn patched(n: &Note, patch: &Map<String, Value>) -> Note {
    let mut v = serde_json::to_value(n).unwrap_or_default();
    for (k, x) in patch { v[k.as_str()] = x.clone(); }
    serde_json::from_value(v).unwrap_or_else(|_| n.clone())
}

impl Core {
    /// One step back: what lies on top goes first. False when there is nothing left, and the host may leave.
    pub fn back(&mut self) -> bool {
        if self.failure.is_some() { self.start_again(); }
        else if self.sheet.is_some() { self.sheet = None; }
        else if self.pairing.is_some() { self.pairing = None; }
        else if self.open.is_some() { self.close(); }
        else if !self.filter().q.is_empty() { self.search(""); }
        else if !self.filter().tag.is_empty() { let f = Filter { tag: String::new(), ..self.filter() }; self.show(f); }
        else if self.page != Page::Home { self.visit(Page::Home); }
        else { return false; }
        true
    }
    pub(crate) fn push(&mut self, d: Deed) { self.deeds.push(d); }

    /// The core changes what is in the add box.
    fn fill(&mut self, text: String) { self.draft = text.clone(); self.box_text = text; self.box_turn += 1; }

    pub fn take_deeds(&mut self) -> Vec<Deed> { std::mem::take(&mut self.deeds) }
    pub fn connected(&self) -> bool { self.connected }
    pub fn server(&self) -> Option<&Server> { self.server.as_ref() }

    /// Everything that was kept, and nothing the first time.
    pub fn start(&mut self, kept: &BTreeMap<String, Value>) {
        fn read<T: serde::de::DeserializeOwned>(v: Option<&Value>) -> Option<T> { serde_json::from_value(v?.clone()).ok() }
        self.settings = read(kept.get("settings")).unwrap_or_default();
        self.tags = read(kept.get("tags")).unwrap_or_default();
        let mut whole = Vec::new();
        for (k, v) in kept {
            if let Some(key) = k.strip_prefix("list:") { if let Some(l) = read(Some(v)) { self.lists.insert(key.into(), l); } }
            else if k.starts_with("whole:") { whole.extend(read::<Note>(Some(v))); }
        }
        whole.sort_by(|a, b| a.updated_at.cmp(&b.updated_at));
        self.whole = Whole::with(whole, 300);
        if let Some(s) = kept.get("server") {
            let text = |k: &str| s[k].as_str().unwrap_or("").to_string();
            let s = Server { url: text("url"), token: text("token"), cf_id: text("cfId"), cf_secret: text("cfSecret") };
            self.connected = !s.url.is_empty() && !s.token.is_empty();
            self.server = (!s.url.is_empty()).then_some(s);
        }
        self.refresh();
    }

    fn keep(&mut self, key: impl Into<String>, value: Value) { self.deeds.push(Deed::Keep { key: key.into(), value: Some(value) }); }
    fn forget(&mut self, key: impl Into<String>) { self.deeds.push(Deed::Keep { key: key.into(), value: None }); }
    pub fn keep_settings(&mut self) { let v = json!(self.settings); self.keep("settings", v); }
    fn keep_server(&mut self) { if let Some(s) = &self.server { let v = json!({ "url": s.url, "token": s.token, "cfId": s.cf_id, "cfSecret": s.cf_secret }); self.keep("server", v); } }
    fn keep_whole(&mut self, n: &Note) {
        if !n.cut() { return; }
        for id in self.whole.keep(n) { self.forget(format!("whole:{id}")); }
        self.keep(format!("whole:{}", n.id), json!(n));
    }

    fn ask(&mut self, server: &Server, job: Job, method: &'static str, path: &str, body: Option<Value>) {
        let request = server.request(method, path, body);
        self.queue(job, request);
    }
    fn queue(&mut self, job: Job, request: Request) {
        self.next += 1;
        self.jobs.insert(self.next, job);
        self.deeds.push(Deed::Request { id: self.next, request });
    }
    /// A request of the signed-in server; nothing without one.
    fn send(&mut self, job: Job, method: &'static str, path: &str, body: Option<Value>) {
        if !self.connected { return; }
        if let Some(s) = self.server.clone() { self.ask(&s, job, method, path, body); }
    }

    pub fn say(&mut self, text: impl Into<String>) { self.say_undo(text, None); }
    fn say_undo(&mut self, text: impl Into<String>, undo: Option<Undo>) {
        let ms = if undo.is_some() { 7000 } else { 3500 };
        let text = text.into();
        self.deeds.push(Deed::Say { text: text.clone(), undo: undo.is_some(), ms });
        self.notice = Some(Notice { text, undo, until: self.now + ms });
    }
    pub fn dismiss(&mut self) { self.notice = None; }
    pub fn undo(&mut self) {
        match self.notice.take().and_then(|n| n.undo) {
            Some(Undo::Change { note, patch }) => self.change(&note, patch),
            Some(Undo::Draft(was)) => { self.fill(was); self.ask_focus += 1; }
            None => {}
        }
    }

    // ---------- connecting ----------

    /// A pairing code that arrived as a link: asked about before it is used.
    pub fn ask_to_pair(&mut self, code: &str) {
        match read_pair_code(code) {
            Some(p) => self.pairing = Some(p),
            None if self.connected => self.say("That is not a TurboKeep pairing code"),
            None => self.bad_code(code),
        }
    }
    /// What the camera read: whoever scans a code in the app itself has already said yes to it.
    pub fn scanned(&mut self, text: &str) { match read_pair_code(text) { Some(p) => self.pair(p), None => self.bad_code(text) } }
    fn bad_code(&mut self, text: &str) { self.failure = Some(Failure { why: code_problem(text).unwrap_or("This isn't a TurboKeep code."), fix: Fix::Scan, detail: String::new() }); }
    pub fn start_again(&mut self) { self.failure = None; }
    pub fn try_again(&mut self) { self.failure = None; if let Some(j) = self.again.clone() { self.connect(j); } }
    pub fn pair(&mut self, p: Pairing) {
        self.pairing = None;
        self.connect(Join { server: Server { url: p.url, token: p.token, cf_id: p.cf_id, cf_secret: p.cf_secret }, code: true, login: None });
    }
    pub fn sign_in(&mut self, url: &str, user: &str, password: &str, cf_id: &str, cf_secret: &str) {
        let url = url.trim();
        let address = if url.starts_with("http://") || url.starts_with("https://") { url.to_string() } else { format!("https://{url}") };
        let server = Server { cf_id: cf_id.trim().into(), cf_secret: cf_secret.trim().into(), ..Server::new(&address, "") };
        self.connect(Join { server, code: false, login: Some((user.trim().into(), password.into())) });
    }
    fn connect(&mut self, j: Join) {
        if self.busy || self.joined { return; }
        self.busy = true; self.failure = None; self.again = Some(j.clone());
        let s = j.server.clone();
        self.ask(&s, Job::Health(j), "GET", "/api/health", None);
    }
    fn not_joined(&mut self, j: &Join, e: ApiError) {
        self.busy = false;
        if self.connected { self.say(e.message); } else { self.failure = Some(failure_of(e.status, &e.message, j.code)); }
    }
    fn join(&mut self, server: Server) {
        let same = self.server.as_ref().is_some_and(|s| s.url == server.url);
        if !same { self.forget_lists(); }
        self.server = Some(server);
        self.keep_server();
        self.busy = false; self.again = None; self.turned_out = false;
        if self.connected { self.say("Connected"); self.refresh(); self.deeds.push(Deed::Widgets); } else { self.joined = true; }
    }
    /// From the first screen to the list, in the look it showed last when nobody has chosen one yet.
    pub fn enter(&mut self, shown: &str) {
        if self.settings.style.is_empty() { self.settings.style = shown.into(); self.keep_settings(); }
        self.connected = true; self.joined = false;
        self.refresh();
        self.deeds.push(Deed::Widgets);
    }
    /// The server no longer knows this device's token: the address and the service token stay, only the sign-in is asked for again.
    fn signed_out(&mut self) {
        if !self.connected { return; }
        if let Some(s) = &mut self.server { s.token.clear(); }
        self.keep_server();
        self.connected = false; self.open = None; self.failure = None; self.turned_out = true;
        self.jobs.clear(); self.ahead.clear();
        // what was typed and not saved waits for the next sign-in to this server
        let now = self.now;
        for s in self.savers.values_mut() { s.answered(Err(&ApiError::new(0, "Signed out")), now); }
    }
    pub fn sign_out(&mut self) {
        if let Some(s) = self.server.clone() { let r = s.request("POST", "/api/auth/logout", None); self.next += 1; self.deeds.push(Deed::Request { id: self.next, request: r }); }
        if let Some(s) = &mut self.server { s.token.clear(); }
        self.keep_server();
        self.connected = false; self.open = None; self.failure = None; self.turned_out = false; self.page = Page::Home;
        self.forget_lists();
        self.deeds.push(Deed::Widgets);
    }
    fn forget_lists(&mut self) {
        let lists: Vec<String> = self.lists.keys().map(|k| format!("list:{k}")).collect();
        let whole: Vec<String> = self.whole.notes().iter().map(|n| format!("whole:{}", n.id)).collect();
        for k in lists.into_iter().chain(whole) { self.forget(k); }
        self.forget("tags");
        self.lists.clear(); self.loaded.clear(); self.filters.clear(); self.tags.clear(); self.archived_tags.clear(); self.elsewhere.clear();
        self.whole.forget(); self.jobs.clear(); self.ahead.clear(); self.savers.clear(); self.finishing.clear();
    }

    // ---------- lists ----------

    pub fn filter_of(&self, p: Page) -> Filter {
        self.filters.iter().find(|f| f.page == p).cloned().unwrap_or_else(|| Filter { page: p, scope: if p == Page::Bin { Scope::All } else { Scope::Tasks }, ..Filter::default() })
    }
    pub fn filter(&self) -> Filter { self.filter_of(self.page) }
    fn set_filter(&mut self, f: Filter) { self.filters.retain(|x| x.page != f.page); self.filters.push(f); }
    fn with_tasks(&self, p: Page) -> bool { self.settings.tasks_in_tags.on(p) }
    fn key(&self, f: &Filter) -> String {
        let mut q = f.query(self.with_tasks(f.page)); q.sort();
        q.iter().map(|(k, v)| format!("{k}={}", enc(v))).collect::<Vec<_>>().join("&")
    }
    fn raw(&self, f: &Filter) -> &[Note] { self.lists.get(&self.key(f)).map_or(&[], |l| l) }
    /// A list as it now is; searches are not written down.
    fn hold(&mut self, f: &Filter, key: String, list: Vec<Note>) {
        if f.q.is_empty() { self.keep(format!("list:{key}"), json!(list)); }
        self.lists.insert(key, list);
    }

    pub fn sort(&self, f: &Filter) -> Sort { self.settings.sorts.get(&f.sort_key()).and_then(|k| Sort::of(k)).unwrap_or(Sort::Manual) }
    pub fn choose_sort(&mut self, f: &Filter, s: Sort) { self.settings.sorts.insert(f.sort_key(), s.key().into()); self.keep_settings(); }

    pub(crate) fn today(&self) -> chrono::NaiveDate { self.time().with_timezone(&self.zone()).date_naive() }
    pub(crate) fn zone(&self) -> FixedOffset { FixedOffset::east_opt(self.offset * 60).unwrap_or_else(|| FixedOffset::east_opt(0).unwrap()) }
    fn time(&self) -> DateTime<Utc> { DateTime::from_timestamp_millis(self.now as i64).unwrap_or_default() }
    fn date_title(&self) -> String { self.time().with_timezone(&self.zone()).format("%A, %-d %b %Y at %H:%M").to_string() }

    /// What the page on screen lists.
    pub fn notes(&self) -> Vec<Note> {
        let f = self.filter();
        let with = self.with_tasks(f.page);
        let list: Vec<Note> = self.raw(&f).iter().filter(|n| f.matches(n, with)).cloned().collect();
        let mut out = f.order(&list, self.sort(&f), self.today(), &self.zone());
        if let Some(ids) = &self.dragged { out.sort_by_key(|n| ids.iter().position(|i| *i == n.id).unwrap_or(usize::MAX)); }
        out
    }
    /// Has the server answered for what is on screen?
    pub fn known(&self) -> bool { self.loaded.contains(&self.key(&self.filter())) }
    pub fn loading(&self) -> bool { self.jobs.values().any(|j| matches!(j, Job::List { .. })) }
    pub fn finishing(&self, id: &str) -> bool { self.finishing.iter().any(|f| f.0 == id) }

    pub fn visit(&mut self, p: Page) {
        if p == self.page { if self.open.is_some() { self.close(); } return; }
        self.close(); self.page = p; self.dragged = None; self.sheet = None;
        self.refresh();
    }
    pub fn show(&mut self, f: Filter) { self.page = f.page; self.set_filter(f); self.dragged = None; self.refresh(); }
    pub fn search(&mut self, q: &str) {
        let page = if self.page == Page::Settings { Page::Home } else { self.page };
        let f = Filter { q: q.trim().into(), ..self.filter_of(page) };
        self.show(f);
    }

    pub fn refresh(&mut self) {
        if !self.connected || self.page == Page::Settings { return; }
        let f = self.filter();
        let key = self.key(&f);
        // only the newest question for the page is listened to
        self.jobs.retain(|_, j| !matches!(j, Job::List { .. } | Job::Elsewhere { .. }));
        let path = format!("/api/notes?{key}");
        self.send(Job::List { filter: f, key }, "GET", &path, None);
    }
    fn refresh_tags(&mut self) {
        let path = |archived: bool, tasks: bool| format!("/api/tags?view={}{}", if archived { "archived" } else { "live" }, if tasks { "&tasks=1" } else { "" });
        let live = path(false, self.with_tasks(Page::Home));
        self.send(Job::Tags { archived: false }, "GET", &live, None);
        if self.page == Page::Archive { let a = path(true, self.with_tasks(Page::Archive)); self.send(Job::Tags { archived: true }, "GET", &a, None); }
    }

    /// The rest of the long notes of a list, a few at a time behind the scenes: they are here before one is opened.
    fn fetch_ahead(&mut self, list: &[Note]) {
        self.ahead = list.iter().filter(|n| n.cut()).take(AHEAD).filter(|n| self.whole.of(n).is_none()).map(|n| n.id.clone()).collect();
        let under_way = self.jobs.values().filter(|j| matches!(j, Job::Ahead)).count();
        for _ in under_way..AHEAD_AT_ONCE { self.ahead_next(); }
    }
    fn ahead_next(&mut self) { if let Some(id) = self.ahead.pop_front() { self.send(Job::Ahead, "GET", &format!("/api/notes/{id}"), None); } }
    /// A finger is on a note: whatever comes next, its text will be here.
    pub fn warm(&mut self, id: &str) {
        if self.find(id).is_some_and(|n| self.whole.of(&n).is_none()) { self.send(Job::Warm, "GET", &format!("/api/notes/{id}"), None); }
    }

    /// A note as a list has it.
    pub fn find(&self, id: &str) -> Option<Note> {
        let here = self.raw(&self.filter()).iter().find(|n| n.id == id);
        here.or_else(|| self.lists.values().flatten().find(|n| n.id == id)).cloned()
    }

    /// Puts a changed note into every list that has it, and into the one on screen when it belongs there.
    fn place(&mut self, n: &Note) {
        let cut = short(n);
        let f = self.filter();
        let key = self.key(&f);
        let add = self.page != Page::Settings && f.matches(&cut, self.with_tasks(f.page)) && !self.raw(&f).iter().any(|x| x.id == n.id);
        let mut changed = Vec::new();
        for (k, list) in &mut self.lists { if let Some(x) = list.iter_mut().find(|x| x.id == n.id) { *x = cut.clone(); changed.push(k.clone()); } }
        if add { self.lists.entry(key.clone()).or_default().insert(0, cut); changed.push(key.clone()); }
        if changed.contains(&key) && f.q.is_empty() { let v = json!(self.lists[&key]); self.keep(format!("list:{key}"), v); }
    }
    fn remove(&mut self, id: &str) {
        let f = self.filter();
        let key = self.key(&f);
        let mut here = false;
        for (k, list) in &mut self.lists { let n = list.len(); list.retain(|x| x.id != id); here |= *k == key && list.len() < n; }
        if here && f.q.is_empty() { let v = json!(self.lists[&key]); self.keep(format!("list:{key}"), v); }
        self.forget(format!("whole:{id}"));
    }

    fn changed(&mut self) { self.widgets_due = Some(self.now + 800); }

    // ---------- changing an item (not its text) ----------

    pub fn change(&mut self, n: &Note, patch: Value) {
        if !self.connected { return; }
        let Some(fields) = patch.as_object() else { return };
        self.place(&patched(n, fields));
        if let Some(o) = self.open.as_mut().filter(|o| o.id == n.id) { if let Some(shown) = &o.note { o.note = Some(patched(shown, fields)); } }
        let tags = ["tags", "archived", "trashed", "onList"].iter().any(|k| fields.contains_key(*k));
        self.send(Job::Change { was: Box::new(n.clone()), tags }, "PATCH", &format!("/api/notes/{}", n.id), Some(patch));
    }

    pub fn toggle_done(&mut self, n: &Note) {
        if n.archived { return self.change(n, json!({ "archived": false })); }
        if !self.finishing(&n.id) { self.finishing.push((n.id.clone(), self.now + TICKING)); }
    }
    /// Archived at once, with the way back: after the tick has played, or when it was swiped away.
    pub(crate) fn finish(&mut self, id: &str) {
        let Some(n) = self.find(id) else { return };
        if self.open.as_ref().is_some_and(|o| o.id == id) { self.close(); }
        self.change(&n, json!({ "archived": true }));
        // a task that was sent to its tags by this comes back as a task
        let back = Note { archived: true, ..n.clone() };
        self.say_undo(format!("Archived “{}”", n.name()), Some(Undo::Change { note: Box::new(back), patch: json!({ "archived": false, "onList": n.on_list }) }));
    }
    pub fn pin(&mut self, n: &Note) { self.change(n, json!({ "pinned": !n.pinned })); }
    pub fn set_tags(&mut self, n: &Note, tags: Vec<String>, send: bool) {
        let off = send && !tags.is_empty();
        let mut patch = json!({ "tags": tags });
        if off { patch["onList"] = json!(false); }
        self.change(n, patch);
        if off {
            let names: Vec<&str> = tags.iter().map(|t| t.rsplit('.').next().unwrap_or(t)).collect();
            let note = Note { tags: tags.clone(), on_list: false, ..n.clone() };
            self.say_undo(format!("Sent to {}", names.join(", ")), Some(Undo::Change { note: Box::new(note), patch: json!({ "onList": true }) }));
        }
    }
    pub fn to_tasks(&mut self, n: &Note) {
        self.change(n, json!({ "onList": true }));
        let note = Note { on_list: true, ..n.clone() };
        self.say_undo(format!("Sent “{}” to your tasks", n.name()), Some(Undo::Change { note: Box::new(note), patch: json!({ "onList": false }) }));
    }
    /// `day`: "2027-02-14", kept as noon there, as the web and the phone have always written it.
    pub fn set_due(&mut self, n: &Note, day: Option<&str>) {
        let iso = day.and_then(|d| chrono::NaiveDate::parse_from_str(d, "%Y-%m-%d").ok()).and_then(|d| d.and_hms_opt(12, 0, 0)?.and_local_timezone(self.zone()).single()).map(|t| t.with_timezone(&Utc).to_rfc3339_opts(SecondsFormat::Millis, true));
        if day.is_some() && iso.is_none() { return; }
        self.change(n, json!({ "dueDate": iso }));
    }
    pub fn set_progress(&mut self, n: &Note, v: f64) { self.change(n, json!({ "percentDone": v })); }
    pub fn bin(&mut self, n: &Note) {
        if self.open.as_ref().is_some_and(|o| o.id == n.id) { self.close(); }
        self.change(n, json!({ "trashed": true }));
        let note = Note { trashed: true, ..n.clone() };
        self.say_undo(format!("Moved “{}” to the bin", n.name()), Some(Undo::Change { note: Box::new(note), patch: json!({ "trashed": false }) }));
    }
    pub fn restore(&mut self, n: &Note) { self.change(n, json!({ "trashed": false })); }
    pub fn delete_forever(&mut self, id: &str) {
        if self.open.as_ref().is_some_and(|o| o.id == id) { self.open = None; }
        self.savers.remove(id);
        self.send(Job::Delete { id: id.into() }, "DELETE", &format!("/api/notes/{id}"), None);
    }
    pub fn empty_bin(&mut self) { self.send(Job::EmptyBin, "POST", "/api/notes/empty-trash", None); }

    // ---------- your own order ----------

    /// A dragged note passes another.
    pub fn shift(&mut self, id: &str, past: &str) {
        let mut ids = self.dragged.clone().unwrap_or_else(|| self.notes().into_iter().map(|n| n.id).collect());
        let (Some(to), Some(from)) = (ids.iter().position(|i| i == past), ids.iter().position(|i| i == id)) else { return };
        let it = ids.remove(from);
        ids.insert(to, it);
        self.dragged = Some(ids);
    }
    /// The dragged note is let go.
    pub fn drop_note(&mut self, id: &str) {
        let (Some(ids), Some(note)) = (self.dragged.clone(), self.find(id)) else { return };
        let Some(i) = ids.iter().position(|x| x == id) else { return };
        let f = self.filter();
        // turned round, what is above it on screen comes after it in your order
        let back = self.sort(&f) == Sort::ManualBack;
        // pinned items have an order of their own
        let near = |k: Option<usize>| k.and_then(|k| ids.get(k)).and_then(|id| self.raw(&f).iter().find(|n| n.id == *id)).filter(|n| n.pinned == note.pinned).cloned();
        let (before, after) = (near(i.checked_sub(1)), near(Some(i + 1)));
        let (above, below) = if back { (after, before) } else { (before, after) };
        let p = position_between(above.as_ref().map(|n| n.position), below.as_ref().map(|n| n.position));
        if let Some(position) = p { self.place(&Note { position, ..note }); self.dragged = None; }
        // without a position the order on screen stays until the server has renumbered
        let body = json!({ "above": above.map(|n| n.id), "below": below.map(|n| n.id) });
        self.send(Job::Move, "POST", &format!("/api/notes/{id}/move"), Some(body));
    }

    // ---------- adding ----------

    /// New: to Home, with the keyboard in the add box.
    pub fn compose(&mut self) {
        if self.page != Page::Home { self.visit(Page::Home); }
        self.close();
        let f = self.filter_of(Page::Home);
        if !f.q.is_empty() || f.is_due_soon() { self.show(Filter { q: String::new(), scope: Scope::Tasks, ..f }); }
        self.ask_focus += 1;
    }
    /// `id`: a new random one from the host (it has the randomness).
    fn fresh(&self, id: &str, typed: &str, tags: Vec<String>, on_list: bool) -> Note {
        let over = title_overflow(typed, "", &self.date_title());
        let auto = over.is_some();
        let (title, text) = over.unwrap_or_else(|| (typed.into(), String::new()));
        let now = self.time().to_rfc3339_opts(SecondsFormat::Millis, true);
        let first = self.raw(&self.filter()).iter().map(|n| n.position).reduce(f64::min).unwrap_or(0.0);
        Note { id: id.into(), title, text, auto_title: auto, on_list, tags, position: first - 1.0, created_at: now.clone(), updated_at: now, ..Note::default() }
    }
    fn fields(n: &Note) -> Value { json!({ "id": n.id, "title": n.title, "text": n.text, "autoTitle": n.auto_title, "onList": n.on_list, "tags": n.tags }) }

    /// Adds what is in the box: to the list, or under the tag on screen, or to the tags given.
    pub fn add(&mut self, id: &str, send_to: Vec<String>) {
        if !self.connected { return; }
        let typed = self.draft.trim().to_string();
        if typed.is_empty() { return; }
        self.fill(String::new());
        let tag = self.filter().tag;
        let mut tags: Vec<String> = Vec::new();
        for t in std::iter::once(&tag).chain(&send_to) { if !t.is_empty() && !tags.contains(t) { tags.push(t.clone()); } }
        let shown = self.fresh(id, &typed, tags, tag.is_empty() && send_to.is_empty());
        self.place(&shown);
        self.send(Job::Create { shown: id.into(), typed, sent_to: send_to }, "POST", "/api/notes", Some(Self::fields(&shown)));
    }
    /// Puts away what was typed without adding it.
    pub fn discard(&mut self) {
        let was = self.draft.clone();
        self.fill(String::new());
        if !was.trim().is_empty() { self.say_undo("Not added", Some(Undo::Draft(was))); }
    }
    /// The add box's text; a long one becomes an item with its editor open, and what is typed meanwhile goes with it.
    pub fn type_draft(&mut self, id: &str, text: &str) {
        self.draft = text.into();
        if text.encode_utf16().count() <= LONG_ADD || self.growing || !self.connected { return; }
        self.growing = true;
        let tag = self.filter().tag;
        let on_list = tag.is_empty();
        let shown = self.fresh(id, text, if tag.is_empty() { vec![] } else { vec![tag] }, on_list);
        self.send(Job::Grow { typed: text.into() }, "POST", "/api/notes", Some(Self::fields(&shown)));
    }

    // ---------- the open note ----------

    pub fn state(&self) -> State { self.saver().map_or(State::Saved, |s| s.state) }
    pub fn saver(&self) -> Option<&Saver> { self.savers.get(&self.open.as_ref()?.id) }
    fn saver_mut(&mut self) -> Option<&mut Saver> { self.savers.get_mut(&self.open.as_ref()?.id) }

    pub fn open_note(&mut self, id: &str, pick_tags: bool) {
        if self.open.as_ref().is_some_and(|o| o.id == id) { return; }
        self.close();
        if !self.connected { return; }
        let listed = self.find(id);
        // the whole note is nearly always here already: open it ready to type in, and look on the server afterwards whether it has moved on
        let here = listed.as_ref().and_then(|n| self.whole.of(n));
        let mut note = here.clone().or(listed);
        let mut from = None;
        if let Some(s) = self.savers.get(id) {
            // something of it is still on its way: show that, not what was there before
            if let Some(n) = &note { note = Some(patched(n, &s.unsaved())); }
            from = Some(s.base().into());
        } else if let Some(h) = &here {
            self.savers.insert(id.into(), Saver::new(&h.updated_at));
            from = Some(h.updated_at.clone());
        }
        let writing = note.as_ref().is_none_or(|n| n.text.trim().is_empty());
        self.open = Some(Open { id: id.into(), pick_tags, focus: false, note, writing });
        self.send(Job::Opened { id: id.into(), from }, "GET", &format!("/api/notes/{id}"), None);
    }

    /// Typing in the open note: `field` is "title", "text" or "noteType".
    pub fn typed(&mut self, field: &str, value: &str) {
        let title = self.date_title();
        let now = self.now;
        let Some(o) = &mut self.open else { return };
        let (Some(n), Some(saver)) = (&mut o.note, self.savers.get_mut(&o.id)) else { return };
        match field {
            "title" => {
                if let Some((date, text)) = title_overflow(value, &n.text, &title) {
                    saver.typed("title", json!(date), now); saver.typed("text", json!(text), now); saver.typed("autoTitle", json!(true), now);
                    n.title = date; n.text = text; n.auto_title = true;
                    return;
                }
                n.title = value.into(); n.auto_title = false;
            }
            "noteType" => n.note_type = value.into(),
            _ => n.text = value.into(),
        }
        saver.typed(field, json!(value), now);
    }
    fn dispatch(&mut self, id: &str, s: Option<Send>) {
        let Some(s) = s else { return };
        let Some(server) = self.server.clone() else { return };
        let request = server.update(id, &s.patch, s.base.as_deref());
        self.queue(Job::Save { id: id.into() }, request);
    }
    /// The conflict: save mine over theirs.
    pub fn keep_mine(&mut self) {
        let Some(id) = self.open.as_ref().map(|o| o.id.clone()) else { return };
        let s = self.savers.get_mut(&id).and_then(Saver::keep_mine);
        self.dispatch(&id, s);
    }
    /// The conflict: drop what was typed and show theirs.
    pub fn use_theirs(&mut self) {
        let theirs = self.saver_mut().and_then(Saver::use_theirs);
        if let (Some(t), Some(o)) = (theirs, &mut self.open) { o.note = Some(t.clone()); self.place(&t); }
    }
    /// Save what is waiting (leaving the note, leaving the app).
    pub fn flush(&mut self) {
        if !self.connected { return; }
        let ids: Vec<String> = self.savers.keys().cloned().collect();
        for id in ids { let s = self.savers.get_mut(&id).and_then(|s| s.flush(false)); self.dispatch(&id, s); }
    }
    pub fn close(&mut self) {
        // only this note's: one that is waiting to try again keeps waiting
        if let Some(id) = self.open.as_ref().map(|o| o.id.clone()) { let s = self.savers.get_mut(&id).and_then(|s| s.flush(false)); self.dispatch(&id, s); }
        self.open = None;
        self.sweep();
    }
    /// Lets go of the savers of closed notes that have nothing left to do.
    fn sweep(&mut self) {
        let open = self.open.as_ref().map(|o| o.id.clone());
        self.savers.retain(|id, s| Some(id) == open.as_ref() || s.dirty() || !matches!(s.state, State::Saved | State::Gone));
    }

    pub fn copy_link(&mut self, id: &str) {
        let Some(s) = &self.server else { return };
        let link = format!("{}/home/{id}", s.url);
        self.deeds.push(Deed::Copy(link));
        self.say("Link copied. Paste it into another note to link them.");
    }

    // ---------- answers ----------

    pub fn answer(&mut self, id: u64, status: u16, body: &str) {
        let Some(job) = self.jobs.remove(&id) else { return };
        // connecting is read with the server that is being tried, everything else with the one signed in to
        let server = match &job { Job::Health(j) | Job::Me(j) | Job::Login(j) => j.server.clone(), _ => self.server.clone().unwrap_or_default() };
        let result = server.read(status, body);
        match job {
            Job::Health(j) => self.healthy(j, result),
            Job::Me(j) => match result {
                Ok(_) => self.join(j.server.clone()),
                Err(mut e) => { if e.status == 401 { e.message = "The server answers, but this code's sign-in is no longer valid. Make a new code.".into(); } self.not_joined(&j, e) }
            },
            Job::Login(j) => match result {
                Ok(v) => match v["token"].as_str() {
                    Some(t) => self.join(Server { token: t.into(), ..j.server.clone() }),
                    None => self.not_joined(&j, ApiError::new(502, "The address answered, but not like TurboKeep.")),
                },
                Err(e) => self.not_joined(&j, e),
            },
            job => {
                if result.as_ref().is_err_and(|e| e.status == 401) { return self.signed_out(); }
                self.answered(job, result);
            }
        }
    }

    fn healthy(&mut self, j: Join, result: Result<Value, ApiError>) {
        match result {
            Err(e) if e.status == 0 => { let m = format!("Nothing answered at {}. Check the address, and that this phone can reach it from where it is.", j.server.url); self.not_joined(&j, ApiError::new(0, m)) }
            Err(e) => self.not_joined(&j, e),
            Ok(_) => {
                let s = j.server.clone();
                if let Some((user, password)) = j.login.clone() { self.ask(&s, Job::Login(j), "POST", "/api/auth/login", Some(json!({ "username": user, "password": password, "device": "Android app" }))); }
                else { self.ask(&s, Job::Me(j), "GET", "/api/auth/me", None); }
            }
        }
    }

    fn answered(&mut self, job: Job, result: Result<Value, ApiError>) {
        fn note(r: &Result<Value, ApiError>) -> Result<Note, ApiError> {
            let v = r.clone()?;
            serde_json::from_value(v).map_err(|_| ApiError::new(502, "The address answered, but not like TurboKeep."))
        }
        match job {
            Job::List { filter, key } => match result.and_then(|v| serde_json::from_value::<Vec<Note>>(v).map_err(|_| ApiError::new(502, "The address answered, but not like TurboKeep."))) {
                Ok(list) => {
                    self.hold(&filter, key.clone(), list.clone());
                    self.loaded.insert(key); self.error = None;
                    self.fetch_ahead(&list);
                    self.refresh_tags();
                    self.elsewhere.clear();
                    if !filter.q.is_empty() {
                        for page in [Page::Home, Page::Archive, Page::Bin] {
                            if page == filter.page { continue; }
                            let other = Filter { page, scope: Scope::All, q: filter.q.clone(), tag: String::new() };
                            let path = format!("/api/notes?{}", self.key_of(&other, true));
                            self.send(Job::Elsewhere { page, q: filter.q.clone() }, "GET", &path, None);
                        }
                    }
                }
                Err(e) => self.error = Some(e.message),
            },
            Job::Tags { archived } => if let Some(tags) = result.ok().and_then(|v| serde_json::from_value::<Vec<Tag>>(v).ok()) {
                if archived { self.archived_tags = tags; } else { self.keep("tags", json!(tags)); self.tags = tags; }
            },
            Job::Elsewhere { page, q } => if let Some(n) = result.ok().and_then(|v| v.as_array().map(Vec::len)) {
                if self.filter().q == q && n > 0 { self.elsewhere.retain(|e| e.0 != page); self.elsewhere.push((page, n)); }
            },
            Job::Ahead => {
                match note(&result) { Ok(n) => self.keep_whole(&n), Err(e) if e.status != 404 => self.ahead.clear(), Err(_) => {} }
                self.ahead_next();
            }
            Job::Warm => if let Ok(n) = note(&result) { self.keep_whole(&n); },
            Job::Opened { id, from } => self.opened(id, from, note(&result)),
            Job::Change { was, tags } => match note(&result) {
                Ok(saved) => {
                    self.keep_whole(&saved);
                    self.place(&saved);
                    if let Some(o) = self.open.as_mut().filter(|o| o.id == saved.id) {
                        if let Some(typed) = &o.note { o.note = Some(Note { title: typed.title.clone(), text: typed.text.clone(), note_type: typed.note_type.clone(), auto_title: typed.auto_title, ..saved }); }
                    }
                    if tags { self.refresh_tags(); }
                    self.changed();
                }
                Err(e) => { self.say(e.message); self.place(&was); self.refresh(); }
            },
            Job::Create { shown, typed, sent_to } => match note(&result) {
                Ok(made) => {
                    self.place(&made); self.refresh_tags(); self.changed();
                    if !sent_to.is_empty() { self.say(format!("Sent to {}", sent_to.join(", "))); }
                }
                // what was typed goes back into the box: nothing is lost
                Err(e) => { self.remove(&shown); if self.draft.is_empty() { self.fill(typed); } self.say(e.message); }
            },
            Job::Grow { typed } => {
                self.growing = false;
                match note(&result) {
                    Ok(made) => {
                        self.place(&made); self.changed();
                        self.close();
                        self.savers.insert(made.id.clone(), Saver::new(&made.updated_at));
                        self.open = Some(Open { id: made.id.clone(), pick_tags: false, focus: true, note: Some(made.clone()), writing: true });
                        let all = self.draft.clone();
                        self.fill(String::new());
                        if all != typed { self.typed(if made.auto_title { "text" } else { "title" }, &all); }
                    }
                    Err(e) => self.say(e.message),
                }
            }
            Job::Save { id } => self.saved(id, note(&result)),
            Job::Move => {
                let renumber = self.dragged.take().is_some();
                match note(&result) {
                    Ok(n) => { self.place(&n); if renumber { self.refresh(); } self.changed(); }
                    Err(e) => { self.say(e.message); self.refresh(); }
                }
            }
            Job::Delete { id } => match result { Ok(_) => { self.remove(&id); self.refresh_tags(); } Err(e) => self.say(e.message) },
            Job::EmptyBin => match result {
                Ok(_) => { let f = self.filter_of(Page::Bin); let key = self.key(&f); self.hold(&f, key, Vec::new()); self.refresh(); }
                Err(e) => self.say(e.message),
            },
            Job::Health(_) | Job::Me(_) | Job::Login(_) => {}
        }
    }
    fn key_of(&self, f: &Filter, with_tasks: bool) -> String { f.query(with_tasks).iter().map(|(k, v)| format!("{k}={}", enc(v))).collect::<Vec<_>>().join("&") }

    fn opened(&mut self, id: String, from: Option<String>, result: Result<Note, ApiError>) {
        let open = self.open.as_ref().is_some_and(|o| o.id == id);
        match result {
            Ok(full) => {
                self.keep_whole(&full);
                if !open { return; }
                match from {
                    None => {
                        self.savers.insert(id, Saver::new(&full.updated_at));
                        if let Some(o) = &mut self.open { o.note = Some(full); }
                    }
                    Some(from) => {
                        // typed on, or saved, meanwhile: the saver will find out
                        if full.updated_at != from && self.savers.get_mut(&id).is_some_and(|s| s.follow(&from, &full.updated_at)) {
                            if let Some(o) = &mut self.open { o.note = Some(full.clone()); }
                            self.place(&full);
                        }
                    }
                }
            }
            Err(e) => {
                // out of reach is no reason to close a note that is all here: what you type is sent when the server is back
                let gone = e.status == 404;
                if open && (gone || from.is_none()) {
                    self.say(if gone { "That note no longer exists".into() } else { e.message });
                    self.open = None;
                    self.savers.remove(&id);
                }
            }
        }
    }

    fn saved(&mut self, id: String, result: Result<Note, ApiError>) {
        let now = self.now;
        let Some(s) = self.savers.get_mut(&id) else { return };
        s.answered(result.as_ref(), now);
        let (state, dirty) = (s.state, s.dirty());
        if let Ok(saved) = &result {
            self.keep_whole(saved);
            if let Some(o) = self.open.as_mut().filter(|o| o.id == id && !dirty) { o.note = Some(saved.clone()); }
            self.place(saved);
            self.changed();
        }
        if state == State::Gone {
            self.say("That note was deleted on another device");
            self.remove(&id);
            if self.open.as_ref().is_some_and(|o| o.id == id) { self.open = None; }
        }
        // a note closed while its save was on the way: send what was typed after it
        if self.open.as_ref().is_none_or(|o| o.id != id) {
            let more = self.savers.get_mut(&id).filter(|s| s.state == State::Dirty).and_then(|s| s.flush(false));
            self.dispatch(&id, more);
        }
        self.sweep();
    }

    // ---------- time ----------

    /// When `tick` has something to do next.
    pub fn due(&self) -> Option<u64> {
        let saves = self.savers.values().filter_map(Saver::due).filter(|_| self.connected);
        saves.chain(self.finishing.iter().map(|f| f.1)).chain(self.notice.iter().map(|n| n.until)).chain(self.widgets_due).min()
    }

    pub fn tick(&mut self) {
        let now = self.now;
        if self.notice.as_ref().is_some_and(|n| n.until <= now) { self.notice = None; }
        let done: Vec<String> = self.finishing.iter().filter(|f| f.1 <= now).map(|f| f.0.clone()).collect();
        for id in done { self.finish(&id); self.finishing.retain(|f| f.0 != id); }
        if self.widgets_due.is_some_and(|d| d <= now) { self.widgets_due = None; self.deeds.push(Deed::Widgets); }
        let ids: Vec<String> = if self.connected { self.savers.keys().cloned().collect() } else { Vec::new() };
        for id in ids { let s = self.savers.get_mut(&id).and_then(|s| s.tick(now)); self.dispatch(&id, s); }
    }
}
