//! Whole notes kept on the device. A list only carries the start of a long text; this has the rest, fetched ahead, so that a note opens without waiting.
//! The app writes `notes()` down and hands it back to `with` at the next start.

use crate::note::Note;

#[derive(Debug)]
pub struct Whole { kept: Vec<Note>, most: usize }

impl Default for Whole {
    fn default() -> Self { Whole::with(Vec::new(), 300) }
}

impl Whole {
    pub fn with(kept: Vec<Note>, most: usize) -> Self {
        let mut w = Whole { kept, most };
        w.trim();
        w
    }

    pub fn notes(&self) -> &[Note] { &self.kept }

    /// The whole of a note from a list, when it is here and still the same text. Only a change of the text moves `updatedAt`, so the same stamp is the same text.
    pub fn of(&self, n: &Note) -> Option<Note> {
        if !n.cut() { return Some(n.clone()); }
        let w = self.kept.iter().find(|w| w.id == n.id)?;
        (w.updated_at == n.updated_at).then(|| Note { text: w.text.clone(), ..n.clone() })
    }

    /// Keeps a note that came whole from the server; the ones kept longest ago go first.
    pub fn keep(&mut self, n: &Note) {
        if !n.cut() { return; }
        self.kept.retain(|w| w.id != n.id);
        self.kept.push(n.clone());
        self.trim();
    }

    fn trim(&mut self) {
        let over = self.kept.len().saturating_sub(self.most);
        self.kept.drain(..over);
    }

    pub fn forget(&mut self) { self.kept.clear(); }
}
