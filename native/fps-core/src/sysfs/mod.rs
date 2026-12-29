//! Sysfs write-match helpers (readback verification rules).

/// Extract the bracket-selected item from `a [b] c` scheduler/algorithm nodes.
pub fn bracket_selected(raw: &str) -> Option<String> {
    let start = raw.find('[')?;
    let end = raw[start + 1..].find(']')? + start + 1;
    let inner = raw[start + 1..end].trim();
    if inner.is_empty() {
        None
    } else {
        Some(inner.to_owned())
    }
}

/// Selector match: bracket selection (or trimmed whole) equals requested.
pub fn selector_match(requested: &str, read_back: &str) -> bool {
    let selected = bracket_selected(read_back).unwrap_or_else(|| read_back.trim().to_owned());
    selected == requested.trim()
}

/// Options listed on a selector node (brackets stripped).
pub fn selector_options(raw: Option<&str>) -> Vec<String> {
    raw.unwrap_or("")
        .replace(['[', ']'], " ")
        .split_whitespace()
        .filter(|s| !s.is_empty())
        .map(|s| s.to_owned())
        .collect()
}

/// Default equality match after trim.
pub fn exact_match(requested: &str, read_back: &str) -> bool {
    requested.trim() == read_back.trim()
}

/// Decide write ok from requested + optional readback + match rule name.
pub fn write_ok(requested: &str, read_back: Option<&str>, selector: bool) -> bool {
    match read_back {
        None => false,
        Some(back) if selector => selector_match(requested, back),
        Some(back) => exact_match(requested, back),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bracket_and_options() {
        assert_eq!(bracket_selected("noop [cfq] deadline").as_deref(), Some("cfq"));
        assert!(selector_match("cfq", "noop [cfq] deadline"));
        assert!(!selector_match("noop", "noop [cfq] deadline"));
        assert_eq!(
            selector_options(Some("noop [cfq] deadline")),
            vec!["noop", "cfq", "deadline"]
        );
        assert!(write_ok("1", Some("1"), false));
        assert!(!write_ok("1", None, false));
    }
}
