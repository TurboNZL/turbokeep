//! What a list shows, and in what order. A search looks through the page it is on.

use crate::due::due_soon;
use crate::note::{manual_order, Note};
use chrono::{NaiveDate, TimeZone};
use std::cmp::Ordering;

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Page { #[default] Home, Archive, Bin, Settings }

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Scope { #[default] Tasks, All, Due }

impl Scope {
    pub fn key(self) -> &'static str {
        match self { Scope::Tasks => "list", Scope::All => "all", Scope::Due => "due" }
    }
}

/// The keys are the web client's.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Sort { Manual, ManualBack, Newest, Oldest, Edited, Stale, Due, DueLast, Title, TitleBack }

impl Sort {
    pub const ALL: [Sort; 10] = [Sort::Manual, Sort::ManualBack, Sort::Newest, Sort::Oldest, Sort::Edited, Sort::Stale, Sort::Due, Sort::DueLast, Sort::Title, Sort::TitleBack];
    pub fn key(self) -> &'static str {
        match self {
            Sort::Manual => "manual", Sort::ManualBack => "manual-desc", Sort::Newest => "newest", Sort::Oldest => "oldest", Sort::Edited => "edited",
            Sort::Stale => "edited-asc", Sort::Due => "due", Sort::DueLast => "due-desc", Sort::Title => "title", Sort::TitleBack => "title-desc",
        }
    }
    pub fn of(key: &str) -> Option<Sort> { Sort::ALL.into_iter().find(|s| s.key() == key) }
    /// Your own order, either way round.
    pub fn mine(self) -> bool { matches!(self, Sort::Manual | Sort::ManualBack) }
    /// Is the arrow pointing up (small to large)?
    pub fn up(self) -> bool { matches!(self, Sort::ManualBack | Sort::Oldest | Sort::Stale | Sort::Due | Sort::Title) }
}

/// What a list can be sorted by, each both ways; `first` is the way you get when you pick it.
pub struct SortBy { pub label: &'static str, pub first: Sort, pub other: Sort, pub first_words: &'static str, pub other_words: &'static str }

pub const SORT_BY: [SortBy; 5] = [
    SortBy { label: "My order", first: Sort::Manual, other: Sort::ManualBack, first_words: "Top to bottom", other_words: "Bottom to top" },
    SortBy { label: "Date added", first: Sort::Newest, other: Sort::Oldest, first_words: "Newest first", other_words: "Oldest first" },
    SortBy { label: "Last edited", first: Sort::Edited, other: Sort::Stale, first_words: "Latest first", other_words: "Longest ago first" },
    SortBy { label: "Due date", first: Sort::Due, other: Sort::DueLast, first_words: "Soonest first", other_words: "Latest first" },
    SortBy { label: "Title", first: Sort::Title, other: Sort::TitleBack, first_words: "A to Z", other_words: "Z to A" },
];

#[derive(Clone, Debug, Default)]
pub struct Filter { pub page: Page, pub scope: Scope, pub tag: String, pub q: String }

impl Filter {
    /// Each page and tab remembers its own order.
    pub fn sort_key(&self) -> String {
        let what = if !self.q.is_empty() { "search".into() } else if !self.tag.is_empty() { format!("tag:{}", self.tag) } else { self.scope.key().into() };
        if self.page == Page::Archive { format!("archive:{what}") } else { what }
    }

    pub fn is_due_soon(&self) -> bool {
        self.page != Page::Bin && self.scope == Scope::Due && self.tag.is_empty() && self.q.is_empty()
    }

    pub fn can_reorder(&self, sort: Sort) -> bool {
        self.page != Page::Bin && sort.mine() && self.q.is_empty() && !self.is_due_soon()
    }

    /// What the server is asked for, as name and value.
    pub fn query(&self, with_tasks: bool) -> Vec<(&'static str, String)> {
        let mut out = vec![("excerpt", "1".to_string())];
        match self.page { Page::Archive => out.push(("view", "archived".into())), Page::Bin => out.push(("view", "trashed".into())), _ => {} }
        if !self.q.is_empty() { out.push(("q", self.q.clone())); }
        if self.page == Page::Bin { return out; }
        if !self.tag.is_empty() {
            out.push(("tag", self.tag.clone()));
            if !with_tasks { out.push(("list", "0".into())); }
        } else if self.q.is_empty() {
            match self.scope { Scope::Tasks => out.push(("list", "1".into())), Scope::Due => out.push(("due", "any".into())), Scope::All => {} }
        }
        out
    }

    /// Does a changed note still belong here? (The server chose the list; this keeps it right between answers.)
    pub fn matches(&self, n: &Note, with_tasks: bool) -> bool {
        if self.page == Page::Bin { return n.trashed; }
        if n.trashed || n.archived != (self.page == Page::Archive) { return false; }
        let tagged = self.tag.is_empty() || (n.has_tag(&self.tag) && (with_tasks || !n.on_list));
        if !self.tag.is_empty() || !self.q.is_empty() { return tagged; }
        match self.scope { Scope::Tasks => n.on_list, Scope::Due => n.due_date.is_some(), Scope::All => true }
    }

    pub fn order<Z: TimeZone>(&self, list: &[Note], sort: Sort, today: NaiveDate, zone: &Z) -> Vec<Note> {
        if self.is_due_soon() && self.page != Page::Bin { return due_soon(list, today, zone); }
        let mut out = list.to_vec();
        if self.page == Page::Bin {
            out.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        } else {
            out.sort_by(|a, b| b.pinned.cmp(&a.pinned).then_with(|| by(sort, a, b)));
        }
        out
    }
}

fn by(sort: Sort, a: &Note, b: &Note) -> Ordering {
    let due = |n: &Note, none: &'static str| n.due_date.clone().unwrap_or_else(|| none.into());
    let title = |n: &Note| if n.title.is_empty() { n.text.to_lowercase() } else { n.title.to_lowercase() };
    match sort {
        Sort::Manual => manual_order(a, b),
        Sort::ManualBack => manual_order(b, a),
        Sort::Newest => b.created_at.cmp(&a.created_at),
        Sort::Edited => b.updated_at.cmp(&a.updated_at),
        Sort::Oldest => a.created_at.cmp(&b.created_at),
        Sort::Due => due(a, "9999").cmp(&due(b, "9999")),
        Sort::Title => title(a).cmp(&title(b)),
        Sort::Stale => a.updated_at.cmp(&b.updated_at),
        Sort::DueLast => due(b, "").cmp(&due(a, "")),
        Sort::TitleBack => title(b).cmp(&title(a)),
    }
}
