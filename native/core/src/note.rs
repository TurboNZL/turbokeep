use serde::{Deserialize, Serialize};
use std::cmp::Ordering;

/// The server cuts the texts of a list here (counted as JavaScript counts).
pub const EXCERPT: usize = 400;
pub const TITLE_MAX: usize = 150;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Note {
    pub id: String,
    pub title: String,
    pub text: String,
    pub note_type: String,
    pub pinned: bool,
    pub archived: bool,
    pub trashed: bool,
    pub on_list: bool,
    pub due_date: Option<String>,
    pub percent_done: f64,
    pub position: f64,
    pub tags: Vec<String>,
    pub created_at: String,
    pub updated_at: String,
    pub auto_title: bool,
}

impl Default for Note {
    fn default() -> Self {
        Note {
            id: String::new(), title: String::new(), text: String::new(), note_type: "plain-text".into(),
            pinned: false, archived: false, trashed: false, on_list: true, due_date: None, percent_done: 0.0, position: 0.0,
            tags: Vec::new(), created_at: String::new(), updated_at: String::new(), auto_title: false,
        }
    }
}

impl Note {
    /// The title you wrote: empty when there is none, or when it is only the date the app put there.
    pub fn written_title(&self) -> &str {
        if self.auto_title { "" } else { self.title.trim() }
    }

    /// A short name for menus and messages.
    pub fn name(&self) -> String {
        let first = |s: &str| s.lines().next().unwrap_or("").to_string();
        let mut n = first(self.written_title());
        if n.is_empty() { n = first(self.text.trim()); }
        let n: String = n.chars().take(80).collect();
        if n.is_empty() { "Untitled".into() } else { n }
    }

    /// Is this copy, from a list, possibly missing the end of its text?
    pub fn cut(&self) -> bool {
        self.text.encode_utf16().count() >= EXCERPT
    }

    pub fn has_tag(&self, tag: &str) -> bool {
        self.tags.iter().any(|t| t.strip_prefix(tag).is_some_and(|rest| rest.is_empty() || rest.starts_with('.')))
    }
}

/// Pinned first, then the hand-made position, then the latest edit: the server's "my order".
pub fn manual_order(a: &Note, b: &Note) -> Ordering {
    b.pinned.cmp(&a.pinned).then_with(|| a.position.total_cmp(&b.position)).then_with(|| b.updated_at.cmp(&a.updated_at))
}

/// The position a note dropped between two others gets; `None` when the server has to renumber.
pub fn position_between(above: Option<f64>, below: Option<f64>) -> Option<f64> {
    match (above, below) {
        (Some(a), Some(b)) => (b - a >= 1e-7).then_some((a + b) / 2.0),
        (Some(a), None) => Some(a + 1.0),
        (None, Some(b)) => Some(b - 1.0),
        (None, None) => Some(0.0),
    }
}

/// A title that is too long moves into the description and the date becomes the title. Returns (title, text).
pub fn title_overflow(title: &str, text: &str, date_title: &str) -> Option<(String, String)> {
    if title.encode_utf16().count() <= TITLE_MAX { return None; }
    let text = if text.is_empty() { title.to_string() } else { format!("{title}\n\n{text}") };
    Some((date_title.to_string(), text))
}
