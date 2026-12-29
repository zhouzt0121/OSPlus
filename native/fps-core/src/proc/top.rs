//! top(1) line parsers shared by process / thread monitors.

#[derive(Debug, Clone, PartialEq)]
pub struct TopProcess {
    pub cpu: f32,
    pub rss_kb: i64,
    pub pid: i32,
    pub user: String,
    pub state: String,
    pub args: String,
}

#[derive(Debug, Clone, PartialEq)]
pub struct TopThread {
    pub cpu: f32,
    pub rss_kb: i64,
    pub pid: i32,
    pub tid: i32,
    pub user: String,
    pub state: String,
    pub thread_name: String,
}

/// Parse one top process line: `cpu% res pid user state args...`
pub fn parse_top_process_line(line: &str) -> Option<TopProcess> {
    let trimmed = line.trim();
    if trimmed.is_empty() {
        return None;
    }
    let mut out = Vec::with_capacity(6);
    let mut rest = trimmed;
    for _ in 0..5 {
        let rest_trim = rest.trim_start();
        if rest_trim.is_empty() {
            return None;
        }
        if let Some(sp) = rest_trim.find(char::is_whitespace) {
            out.push(&rest_trim[..sp]);
            rest = &rest_trim[sp..];
        } else {
            return None;
        }
    }
    let last = rest.trim_start();
    if last.is_empty() {
        return None;
    }
    out.push(last);
    let cpu = out[0].parse::<f32>().ok()?;
    let rss_kb = parse_res(out[1]);
    let pid = out[2].parse::<i32>().ok()?;
    Some(TopProcess {
        cpu,
        rss_kb,
        pid,
        user: out[3].to_owned(),
        state: out[4].to_owned(),
        args: out[5].to_owned(),
    })
}

/// Parse one encoded thread line: `cpu|res|pid|tid|user|state|threadName`
pub fn parse_top_thread_line(line: &str) -> Option<TopThread> {
    let trimmed = line.trim();
    if trimmed.is_empty() {
        return None;
    }
    let cols: Vec<&str> = trimmed.split('|').collect();
    if cols.len() < 7 {
        return None;
    }
    let cpu = cols[0].parse::<f32>().ok()?;
    let rss_kb = parse_res(cols[1]);
    let pid = cols[2].parse::<i32>().ok()?;
    let tid = cols[3].parse::<i32>().ok()?;
    let thread_name = cols[6].trim();
    if thread_name.is_empty() {
        return None;
    }
    Some(TopThread {
        cpu,
        rss_kb,
        pid,
        tid,
        user: cols[4].to_owned(),
        state: cols[5].to_owned(),
        thread_name: thread_name.to_owned(),
    })
}

/// Parse `142M` / `3.7M` / `9160` resident memory into KiB.
pub fn parse_res(text: &str) -> i64 {
    let t = text.trim();
    if t.is_empty() {
        return 0;
    }
    let unit = t.chars().last().unwrap();
    let number = match unit {
        'K' | 'k' => t[..t.len() - 1].parse::<f32>().ok(),
        'M' | 'm' => t[..t.len() - 1].parse::<f32>().ok().map(|n| n * 1024.0),
        'G' | 'g' => t[..t.len() - 1]
            .parse::<f32>()
            .ok()
            .map(|n| n * 1024.0 * 1024.0),
        _ => t.parse::<f32>().ok(),
    };
    number.map(|n| n as i64).unwrap_or(0)
}

/// Map top USER column to Android uid.
/// `u{userId}_a{appId}` → userId * 100000 + 10000 + appId (e.g. u0_a525 → 10525).
pub fn uid_from_user(user: &str) -> i32 {
    match user {
        "root" => 0,
        "system" => 1000,
        "shell" => 2000,
        "radio" => 1001,
        _ => parse_u_a(user).unwrap_or_else(|| user.parse().unwrap_or(-1)),
    }
}

fn parse_u_a(user: &str) -> Option<i32> {
    let rest = user.strip_prefix('u')?;
    let (user_part, app_part) = rest.split_once("_a")?;
    let user_id: i32 = user_part.parse().ok()?;
    let app_id: i32 = app_part.parse().ok()?;
    if app_id < 0 {
        None
    } else {
        Some(user_id * 100_000 + 10_000 + app_id)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn process_line_and_res_and_uid() {
        let p = parse_top_process_line("12.5 142M 1234 u0_a525 S com.foo.bar").unwrap();
        assert!((p.cpu - 12.5).abs() < 0.01);
        assert_eq!(p.rss_kb, 142 * 1024);
        assert_eq!(p.pid, 1234);
        assert_eq!(p.user, "u0_a525");
        assert_eq!(uid_from_user("u0_a525"), 10_000 + 525);
        assert_eq!(uid_from_user("root"), 0);
        assert_eq!(parse_res("3.7M"), (3.7 * 1024.0) as i64);
        assert_eq!(parse_res("9160"), 9160);
    }

    #[test]
    fn thread_pipe_line() {
        let t = parse_top_thread_line("1.2|8.0M|100|101|u0_a1|R|RenderThread").unwrap();
        assert_eq!(t.tid, 101);
        assert_eq!(t.thread_name, "RenderThread");
    }
}
