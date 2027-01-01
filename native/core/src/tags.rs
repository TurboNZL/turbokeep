use serde::{Deserialize, Serialize};

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Tag { pub title: String, pub emoji: String, pub color: String, pub count: i64, pub keep_tasks: bool, pub retired: bool }

/// A tag as the tag sheet shows it: `total` includes its sub-tags; `implied`: it only exists as the front of a sub-tag's name.
#[derive(Clone, Debug)]
pub struct TreeTag { pub tag: Tag, pub total: i64, pub implied: bool }

impl TreeTag {
    pub fn depth(&self) -> usize { self.tag.title.matches('.').count() }
    pub fn name(&self) -> &str { self.tag.title.rsplit('.').next().unwrap_or("") }
}

fn under(title: &str, parent: &str) -> bool {
    title.strip_prefix(parent).is_some_and(|r| r.is_empty() || r.starts_with('.'))
}

/// The front of a dotted name, `parts` long.
fn front(title: &str, parts: usize) -> String {
    title.split('.').take(parts).collect::<Vec<_>>().join(".")
}

pub fn tag_tree(tags: &[Tag], looks: &[Tag], all: bool) -> Vec<TreeTag> {
    let mut titles: Vec<String> = tags.iter().flat_map(|t| (1..=t.title.split('.').count()).map(move |n| front(&t.title, n))).collect();
    // a dot sorts before every other character, so that children follow their parent
    titles.sort_by_key(|t| (t.to_lowercase().replace('.', "\0"), t.clone()));
    titles.dedup();
    titles.into_iter().map(|title| {
        let own = tags.iter().rev().find(|t| t.title == title);
        let mut tag = own.or_else(|| looks.iter().find(|t| t.title == title)).cloned().unwrap_or_default();
        tag.count = own.map_or(0, |t| t.count);
        tag.title = title.clone();
        TreeTag { total: tags.iter().filter(|t| under(&t.title, &title)).map(|t| t.count).sum(), implied: own.is_none(), tag }
    }).filter(|t| all || t.total > 0).collect()
}

/// A tag's own colour, else its nearest parent's ("" when none). Six hex digits without a #.
pub fn color_of(all: &[Tag], title: &str) -> String {
    (1..=title.split('.').count()).rev().find_map(|n| {
        let t = front(title, n);
        all.iter().find(|a| a.title == t).map(|a| a.color.clone()).filter(|c| !c.is_empty())
    }).unwrap_or_default()
}

pub fn clean_tag(t: &str) -> String {
    t.trim().trim_matches('.').split('.').map(str::trim).collect::<Vec<_>>().join(".")
}
