//! CPU list / frequency text helpers.

/// Parse `0-3,6-7` / `0 1 2 3` style CPU lists (possible/present/related_cpus).
pub fn parse_cpu_list(raw: &str) -> Vec<i32> {
    let mut result = Vec::new();
    for part in raw.split(|c: char| c == ',' || c.is_whitespace()) {
        let p = part.trim();
        if p.is_empty() {
            continue;
        }
        if let Some((a, b)) = p.split_once('-') {
            let from = match a.trim().parse::<i32>() {
                Ok(v) => v,
                Err(_) => continue,
            };
            let to = match b.trim().parse::<i32>() {
                Ok(v) => v,
                Err(_) => continue,
            };
            if from <= to {
                result.extend(from..=to);
            }
        } else if let Ok(v) = p.parse::<i32>() {
            result.push(v);
        }
    }
    result.sort_unstable();
    result
}

/// kHz text → value; non-positive / unparsable → -1.
pub fn khz_of(raw: Option<&str>) -> i64 {
    raw.and_then(|s| s.trim().parse::<i64>().ok())
        .filter(|&v| v > 0)
        .unwrap_or(-1)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cpu_list_ranges_and_spaces() {
        assert_eq!(parse_cpu_list("0-3,6-7"), vec![0, 1, 2, 3, 6, 7]);
        assert_eq!(parse_cpu_list("0 1 2 3"), vec![0, 1, 2, 3]);
        assert_eq!(parse_cpu_list("  4 "), vec![4]);
    }

    #[test]
    fn khz_sentinel() {
        assert_eq!(khz_of(Some("1804800")), 1_804_800);
        assert_eq!(khz_of(Some("0")), -1);
        assert_eq!(khz_of(Some("")), -1);
        assert_eq!(khz_of(None), -1);
    }
}
