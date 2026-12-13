//! Waywatch core. Everything crosses into Kotlin as UTF-8 text:
//! the request's first line is the command, fields are tab separated.
mod brain;
mod geo;
mod incidents;
mod jni;

pub fn dispatch(req: &str) -> String {
    let (cmd, rest) = req.split_once('\n').unwrap_or((req, ""));
    match cmd {
        "chat" => brain::chat(rest),
        "tiles" => geo::tiles_cmd(rest),
        "simplify" => geo::simplify_cmd(rest),
        "evaluate" => incidents::evaluate(rest),
        "interval" => interval(rest),
        _ => String::new(),
    }
}

/// Free tier is 2,500 incident requests a month, so stay at 75 a day.
pub const DAILY_CAP: u32 = 75;

/// "wanted_minutes\twindow_minutes\ttiles" -> minutes between checks.
fn interval(s: &str) -> String {
    let v: Vec<u32> = s.trim().split('\t').filter_map(|x| x.parse().ok()).collect();
    if v.len() != 3 {
        return "30".into();
    }
    let needed = (v[1] * v[2]).div_ceil(DAILY_CAP);
    v[0].max(needed).max(15).to_string()
}

#[cfg(test)]
mod tests {
    #[test]
    fn interval_respects_budget() {
        assert_eq!(super::dispatch("interval\n30\t840\t1"), "30");
        assert_eq!(super::dispatch("interval\n15\t840\t5"), "56");
    }
}
