//! The base of each page: the steady names of what can be on it. A layout says where each stands on one platform.
use turbo_screens::{pages, Area, Layout, PageName, Screen};

pages! {
    Home { Add, Notes, Nothing, Elsewhere, Trouble, Busy, Sort, Tags, Due, Search, TagRail }
    Bin { Notes, Nothing, Trouble, Busy, Empty }
    Editor { Conflict, Title, Text, Kind, State, Read, Pin, Done, More, Busy }
    Preferences { Look, Items, Connection, ThisApp }
}

/// The phone, and for now every platform: the order the core gives.
pub const LAYOUTS: &[Layout] = &[
    Layout { page: Home::PAGE, put: &[(Area::Main, &["Trouble", "Add", "Busy", "Notes", "Nothing", "Elsewhere"]), (Area::Rail, &["TagRail"]), (Area::Bar, &["Search", "Tags", "Due", "Sort"])], not: &[] },
    Layout { page: Bin::PAGE, put: &[(Area::Main, &["Trouble", "Busy", "Notes", "Nothing"]), (Area::Bar, &["Empty"])], not: &[] },
    Layout { page: Editor::PAGE, put: &[(Area::Main, &["Conflict", "Busy", "Title", "Text", "Kind", "State"]), (Area::Bar, &["Read", "Pin", "Done", "More"])], not: &[] },
    Layout { page: Preferences::PAGE, put: &[(Area::Main, &["Look", "Items", "Connection", "ThisApp"])], not: &[] },
];

pub fn arrange(page: &str, s: &mut Screen) {
    if let Some(l) = LAYOUTS.iter().find(|l| l.page == page) { l.arrange(s); }
}
