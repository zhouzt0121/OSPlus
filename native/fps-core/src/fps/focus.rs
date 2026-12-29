//! dumpsys window focus parsing.

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Focus {
    pub pkg: String,
    pub component: String,
}

const SYSTEM_WINDOWS: [&str; 5] = [
    "NotificationShade",
    "StatusBar",
    "NavigationBar",
    "InputMethod",
    "PopupWindow",
];

/// Prefer the actual focused window; fall back to mFocusedApp for system overlays.
pub fn parse_focus(text: &str) -> Option<Focus> {
    if let Some(after_marker) = text
        .split_once("mCurrentFocus=Window{")
        .map(|(_, rest)| rest)
    {
        if let Some((window, _)) = after_marker.split_once('}') {
            let fields: Vec<&str> = window.split_whitespace().collect();
            if fields.len() >= 3 && is_user_id(fields[1]) {
                if let Some((pkg, component)) = fields[2].split_once('/') {
                    if pkg.contains('.') && !component.is_empty() {
                        return Some(Focus {
                            pkg: pkg.to_owned(),
                            component: format!("{pkg}/{component}"),
                        });
                    }
                }
            }
        }
    }

    let after_marker = text.split_once("mFocusedApp=")?.1;
    for token in after_marker.split_whitespace() {
        let Some((pkg, component)) = token.split_once('/') else {
            continue;
        };
        if !is_focus_package(pkg) || !pkg.contains('.') || SYSTEM_WINDOWS.contains(&pkg) {
            continue;
        }
        let component_end = component
            .char_indices()
            .take_while(|(_, ch)| is_component_char(*ch))
            .map(|(index, ch)| index + ch.len_utf8())
            .last()
            .unwrap_or(0);
        if component_end == 0 {
            continue;
        }
        let component = &component[..component_end];
        return Some(Focus {
            pkg: pkg.to_owned(),
            component: format!("{pkg}/{component}"),
        });
    }
    None
}

fn is_user_id(value: &str) -> bool {
    value
        .strip_prefix('u')
        .is_some_and(|digits| !digits.is_empty() && digits.bytes().all(|b| b.is_ascii_digit()))
}

fn is_focus_package(value: &str) -> bool {
    let mut chars = value.chars();
    chars.next().is_some_and(|ch| ch.is_ascii_alphabetic())
        && chars.all(|ch| ch.is_ascii_alphanumeric() || ch == '_' || ch == '.')
}

fn is_component_char(ch: char) -> bool {
    ch.is_ascii_alphanumeric() || ch == '_' || ch == '.' || ch == '$'
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn focus_prefers_current_window() {
        let current = parse_focus(
            "mCurrentFocus=Window{9a1b2c u0 com.tencent.tmgp.sgame/com.tencent.tmgp.sgame.SGameActivity}\nmFocusedApp=ActivityRecord{1f2e u0 com.other.app/.Main t42}",
        );
        assert_eq!(
            current,
            Some(Focus {
                pkg: "com.tencent.tmgp.sgame".to_owned(),
                component: "com.tencent.tmgp.sgame/com.tencent.tmgp.sgame.SGameActivity".to_owned()
            })
        );

        let shade = parse_focus(
            "mCurrentFocus=Window{abc u0 NotificationShade}\nmFocusedApp=ActivityRecord{1 u0 com.foo.bar/.Main t3}",
        );
        assert_eq!(shade.map(|focus| focus.pkg), Some("com.foo.bar".to_owned()));
        assert_eq!(parse_focus("mCurrentFocus=null"), None);
    }
}
