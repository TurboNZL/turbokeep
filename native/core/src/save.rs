//! Saving what is typed, as the web editor does it: after a pause, at least every few seconds, never over a newer change.
//! Times are milliseconds from the app's clock.

use crate::api::ApiError;
use crate::note::Note;
use serde_json::{Map, Value};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum State { Saved, Dirty, Saving, Offline, Conflict, Gone }

impl State {
    pub fn label(self) -> &'static str {
        match self { State::Saved => "Saved", State::Dirty => "Typing…", State::Saving => "Saving…", State::Offline => "Offline: will retry", State::Conflict => "Changed elsewhere", State::Gone => "Deleted elsewhere" }
    }
}

/// The update to send now: `Server::update(id, patch, base)`.
#[derive(Clone, Debug, PartialEq)]
pub struct Send { pub patch: Value, pub base: Option<String> }

/// One open note.
#[derive(Debug)]
pub struct Saver {
    base: String,
    pending: Option<Map<String, Value>>,
    first_typed: u64,
    due: Option<u64>,
    sending: Option<Map<String, Value>>,
    theirs: Option<Note>,
    pub state: State,
}

impl Saver {
    /// `base`: the `updatedAt` of the text this starts from.
    pub fn new(base: &str) -> Self { Saver { base: base.into(), pending: None, first_typed: 0, due: None, sending: None, theirs: None, state: State::Saved } }

    pub fn base(&self) -> &str { &self.base }
    pub fn dirty(&self) -> bool { self.pending.is_some() }
    pub fn theirs(&self) -> Option<&Note> { self.theirs.as_ref() }
    /// What was typed and the server has not confirmed: on its way, or waiting.
    pub fn unsaved(&self) -> Map<String, Value> {
        let mut all = self.sending.clone().unwrap_or_default();
        all.extend(self.pending.clone().unwrap_or_default());
        all
    }
    /// When to call `tick` next.
    pub fn due(&self) -> Option<u64> { self.due }

    /// The server turned out to have a newer text than `from`: go on from that one, unless something was typed or saved meanwhile.
    pub fn follow(&mut self, from: &str, newer: &str) -> bool {
        if self.pending.is_some() || self.sending.is_some() || self.theirs.is_some() || self.base != from { return false; }
        self.base = newer.into();
        true
    }

    pub fn typed(&mut self, field: &str, value: Value, now: u64) {
        if self.pending.is_none() { self.first_typed = now; }
        self.pending.get_or_insert_with(Map::new).insert(field.into(), value);
        if self.theirs.is_some() { return; }
        self.state = State::Dirty;
        self.due = Some(now + (self.first_typed + 4000).saturating_sub(now).min(700));
    }

    pub fn tick(&mut self, now: u64) -> Option<Send> {
        if self.due.is_none_or(|d| now < d) { return None; }
        self.flush(false)
    }

    /// Save now: leaving the note. `force` writes over a newer change.
    pub fn flush(&mut self, force: bool) -> Option<Send> {
        self.due = None;
        if self.sending.is_some() || (self.theirs.is_some() && !force) { return None; }
        let patch = self.pending.take()?;
        self.theirs = None;
        self.state = State::Saving;
        self.sending = Some(patch.clone());
        Some(Send { patch: Value::Object(patch), base: (!force).then(|| self.base.clone()) })
    }

    /// The server's answer to the last `Send`.
    pub fn answered(&mut self, result: Result<&Note, &ApiError>, now: u64) {
        let Some(mut patch) = self.sending.take() else { return };
        match result {
            Ok(saved) => {
                self.base = saved.updated_at.clone();
                self.state = if self.pending.is_none() { State::Saved } else { State::Dirty };
                if self.pending.is_some() { self.due = Some(now + 300); }
            }
            Err(e) => {
                // what was typed while this was on its way wins
                patch.extend(self.pending.take().unwrap_or_default());
                self.pending = Some(patch);
                self.due = None;
                match (e.status, &e.theirs) {
                    (409, Some(t)) => { self.theirs = Some(t.clone()); self.state = State::Conflict; }
                    (404, _) => { self.pending = None; self.state = State::Gone; }
                    _ => { self.state = State::Offline; self.due = Some(now + 5000); }
                }
            }
        }
    }

    /// The conflict: save mine over theirs.
    pub fn keep_mine(&mut self) -> Option<Send> {
        let t = self.theirs.take()?;
        self.base = t.updated_at;
        self.flush(false)
    }

    /// The conflict: drop what was typed. Returns their note, to show.
    pub fn use_theirs(&mut self) -> Option<Note> {
        let t = self.theirs.take()?;
        self.base = t.updated_at.clone();
        self.pending = None;
        self.due = None;
        self.state = State::Saved;
        Some(t)
    }
}
