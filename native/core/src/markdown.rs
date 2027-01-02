//! A small Markdown reader for notes: the same things the web client shows, as blocks and spans a screen can draw.

use fancy_regex::Regex;
use std::sync::LazyLock;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Span { pub text: String, pub bold: bool, pub italic: bool, pub code: bool, pub link: Option<String> }

#[derive(Clone, Debug, PartialEq)]
pub enum Block {
    Heading { level: usize, spans: Vec<Span> },
    Paragraph(Vec<Span>),
    /// `ticked`: it is a line of a checklist. `line`: where it stands in the text, for `tick`.
    Item { depth: usize, mark: String, spans: Vec<Span>, ticked: Option<bool>, line: usize },
    Quote(Vec<Span>),
    /// Code, and tables, which a phone shows best as they were typed.
    Code(String),
    Rule,
}

fn re(s: &str) -> Regex { Regex::new(s).expect("a fixed pattern") }
static INLINE: LazyLock<Regex> = LazyLock::new(|| re(r"`([^`]+)`|\*\*([^*]+)\*\*|(?<![\w*])\*([^*\s][^*]*)\*(?![\w*])|(?<![\w_])_([^_\s][^_]*)_(?![\w_])|\[([^\]]+)\]\(([^)\s]+)[^)]*\)|(https?://[^\s<>)]+[^\s<>).,;:!?])"));
static ITEM: LazyLock<Regex> = LazyLock::new(|| re(r"^(\s*)([-*+]|\d+[.)])\s+(.*)$"));
static SPECIAL: LazyLock<Regex> = LazyLock::new(|| re(r"^\s*(#{1,6}\s|```|~~~|>|\||([-*_])(\s*\2){2,}\s*$)"));
static HEADING: LazyLock<Regex> = LazyLock::new(|| re(r"^\s*#{1,6}\s"));
static RULE: LazyLock<Regex> = LazyLock::new(|| re(r"^\s*([-*_])(\s*\1){2,}\s*$"));
static OPENING: LazyLock<Regex> = LazyLock::new(|| re(r"^(#{1,6}|>|[-*+]|\d+[.)])\s+"));

fn is(r: &Regex, s: &str) -> bool { r.is_match(s).unwrap_or(false) }

fn plain(s: &str) -> Span { Span { text: s.into(), ..Span::default() } }

pub fn spans(s: &str) -> Vec<Span> {
    let mut out = Vec::new();
    let mut at = 0;
    for m in INLINE.captures_iter(s).map_while(Result::ok) {
        let whole = m.get(0).expect("the whole match");
        if whole.start() > at { out.push(plain(&s[at..whole.start()])); }
        let g = |i: usize| m.get(i).map(|x| x.as_str());
        out.push(if let Some(t) = g(1) { Span { code: true, ..plain(t) } }
            else if let Some(t) = g(2) { Span { bold: true, ..plain(t) } }
            else if let Some(t) = g(3).or_else(|| g(4)) { Span { italic: true, ..plain(t) } }
            else if let Some(t) = g(5) {
                // only addresses a browser or a mail app opens become links
                let link = g(6).filter(|l| { let l = l.to_ascii_lowercase(); ["http://", "https://", "mailto:"].iter().any(|p| l.starts_with(p) && l.len() > p.len()) });
                Span { link: link.map(Into::into), ..plain(t) }
            } else { let t = g(7).unwrap_or(""); Span { link: Some(t.into()), ..plain(t) } });
        at = whole.end();
    }
    if at < s.len() { out.push(plain(&s[at..])); }
    out
}

pub fn markdown(src: &str) -> Vec<Block> {
    let src = src.replace("\r\n", "\n");
    let lines: Vec<&str> = src.split('\n').collect();
    let mut out = Vec::new();
    let mut i = 0;
    while i < lines.len() {
        let l = lines[i];
        let t = l.trim_start();
        if l.trim().is_empty() {
            i += 1;
        } else if t.starts_with("```") || t.starts_with("~~~") {
            let fence = &t[..3];
            let end = (i + 1..lines.len()).find(|&j| lines[j].trim_start().starts_with(fence)).unwrap_or(lines.len());
            out.push(Block::Code(lines[i + 1..end].join("\n")));
            i = end + 1;
        } else if is(&HEADING, l) {
            let level = t.chars().take_while(|&c| c == '#').count();
            out.push(Block::Heading { level, spans: spans(t[level..].trim().trim_end_matches('#').trim()) });
            i += 1;
        } else if is(&RULE, l) {
            out.push(Block::Rule);
            i += 1;
        } else if t.starts_with('>') {
            let q: Vec<&str> = lines[i..].iter().take_while(|l| l.trim_start().starts_with('>')).map(|l| l.trim_start()[1..].trim_start()).collect();
            i += q.len();
            out.push(Block::Quote(spans(&q.join("\n"))));
        } else if t.starts_with('|') {
            let table: Vec<&str> = lines[i..].iter().take_while(|l| l.trim_start().starts_with('|')).map(|l| l.trim()).collect();
            i += table.len();
            out.push(Block::Code(table.join("\n")));
        } else if let Ok(Some(m)) = ITEM.captures(l) {
            let g = |n: usize| m.get(n).map_or("", |x| x.as_str());
            let depth = (g(1).replace('\t', "  ").chars().count() / 2).min(4);
            let mark = if g(2).starts_with(|c: char| c.is_ascii_digit()) { g(2).to_string() } else { "•".into() };
            let (ticked, rest) = boxed(g(3));
            out.push(Block::Item { depth, mark, spans: spans(rest), ticked, line: i });
            i += 1;
        } else {
            let more = lines[i + 1..].iter().take_while(|l| !l.trim().is_empty() && !is(&ITEM, l) && !is(&SPECIAL, l)).count();
            out.push(Block::Paragraph(spans(&lines[i..=i + more].iter().map(|l| l.trim()).collect::<Vec<_>>().join("\n"))));
            i += 1 + more;
        }
    }
    out
}

/// "[ ] milk" is a box not yet ticked.
fn boxed(s: &str) -> (Option<bool>, &str) {
    for (mark, on) in [("[ ]", false), ("[x]", true), ("[X]", true)] {
        if let Some(rest) = s.strip_prefix(mark) { if rest.is_empty() || rest.starts_with(' ') { return (Some(on), rest.trim_start()); } }
    }
    (None, s)
}

/// The text with the box on that line ticked or unticked; `None` when there is none there.
pub fn tick(text: &str, line: usize) -> Option<String> {
    let mut lines: Vec<String> = text.split('\n').map(String::from).collect();
    let l = lines.get_mut(line)?;
    let body = ITEM.captures(l).ok().flatten()?.get(3)?.start();
    let now = boxed(&l[body..]).0?;
    l.replace_range(body..body + 3, if now { "[ ]" } else { "[x]" });
    Some(lines.join("\n"))
}

/// The words of a Markdown text without its marks, a line for each block: for the preview in a list.
pub fn plain_text(text: &str) -> String {
    let words = |s: Vec<Span>| s.into_iter().map(|s| s.text).collect::<String>();
    markdown(text).into_iter().filter_map(|b| match b {
        Block::Heading { spans, .. } | Block::Item { spans, .. } => Some(words(spans)),
        Block::Paragraph(s) | Block::Quote(s) => Some(words(s)),
        Block::Code(c) => Some(c),
        Block::Rule => None,
    }).collect::<Vec<_>>().join("\n")
}

/// The first line of a note without its marks, for a preview.
pub fn first_line(text: &str, is_markdown: bool) -> String {
    let Some(l) = text.lines().map(str::trim).find(|l| !l.is_empty()) else { return String::new() };
    if !is_markdown { return l.into(); }
    let bare = OPENING.replace(l, "");
    spans(&bare).into_iter().map(|s| s.text).collect()
}

/// The ids of the notes a text links to.
pub fn linked_notes(text: &str) -> Vec<String> {
    static LINK: LazyLock<Regex> = LazyLock::new(|| re(r"(?i)/home/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})"));
    let mut out: Vec<String> = Vec::new();
    for m in LINK.captures_iter(text).map_while(Result::ok) {
        let id = m.get(1).expect("the id").as_str().to_lowercase();
        if !out.contains(&id) { out.push(id); }
    }
    out
}
