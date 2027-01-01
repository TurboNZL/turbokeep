use crate::note::{manual_order, Note};
use chrono::{DateTime, Days, Months, NaiveDate, TimeZone};

/// The day an instant falls on in a zone.
pub fn day<Z: TimeZone>(iso: &str, zone: &Z) -> Option<NaiveDate> {
    DateTime::parse_from_rfc3339(iso).ok().map(|t| t.with_timezone(zone).date_naive())
}

/// Overdue, then the five due next; when the fifth falls within a day, week, month or 3 months, everything else due in that frame stays too.
pub fn due_soon<Z: TimeZone>(list: &[Note], today: NaiveDate, zone: &Z) -> Vec<Note> {
    let mut dated: Vec<(&Note, NaiveDate)> = list.iter().filter_map(|n| Some((n, day(n.due_date.as_deref()?, zone)?))).collect();
    dated.sort_by(|a, b| a.0.due_date.cmp(&b.0.due_date).then_with(|| manual_order(a.0, b.0)));
    let (overdue, coming): (Vec<_>, Vec<_>) = dated.into_iter().partition(|(_, d)| *d < today);
    let end = coming.get(4).filter(|_| coming.len() > 5).map(|&(_, last)| {
        [today.checked_add_days(Days::new(1)), today.checked_add_days(Days::new(7)), today.checked_add_months(Months::new(1)), today.checked_add_months(Months::new(3))]
            .into_iter().flatten().find(|end| last <= *end).unwrap_or(last)
    });
    overdue.into_iter().chain(coming.into_iter().filter(|(_, d)| end.is_none_or(|e| *d <= e))).map(|(n, _)| n.clone()).collect()
}
