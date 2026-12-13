//! Decides which TomTom incidents actually affect a saved route or area.
use crate::geo::{dist, parse_line, parse_pt, seg_dist, xy, Pt};

const NEAR_M: f64 = 45.0;

/// True if the incident lies along the route, travelling the same way.
pub fn on_route(route: &[Pt], inc: &[Pt]) -> bool {
    let near = |p: Pt| route.windows(2).filter(move |w| seg_dist(p, w[0], w[1]) <= NEAR_M);
    if inc.len() < 2 {
        return inc.first().is_some_and(|&p| near(p).next().is_some());
    }
    let mut matched = 0.0;
    let mut total = 0.0;
    for s in inc.windows(2) {
        let len = dist(s[0], s[1]);
        let n = (len / 25.0).ceil().max(1.0) as usize;
        let (ix, iy) = xy(s[0], s[1]);
        for i in 0..n {
            let t = (i as f64 + 0.5) / n as f64;
            let p = (s[0].0 + (s[1].0 - s[0].0) * t, s[0].1 + (s[1].1 - s[0].1) * t);
            total += len / n as f64;
            // cos(angle) > 0.5 means within 60 degrees of our heading
            let same_way = near(p).any(|w| {
                let (rx, ry) = xy(w[0], w[1]);
                let d = ix.hypot(iy) * rx.hypot(ry);
                d > 0.0 && (ix * rx + iy * ry) / d > 0.5
            });
            if same_way {
                matched += len / n as f64;
            }
        }
    }
    // A side road only touches the route briefly; a real hit overlaps it.
    total > 0.0 && (matched >= 120.0 || matched / total >= 0.5)
}

fn label(cat: u32) -> &'static str {
    match cat {
        1 => "Accident",
        2 => "Fog",
        3 => "Dangerous conditions",
        4 => "Heavy rain",
        5 => "Ice",
        6 => "Traffic jam",
        7 => "Lane closed",
        8 => "Road closed",
        9 => "Roadworks",
        10 => "Strong wind",
        11 => "Flooding",
        14 => "Broken down vehicle",
        _ => "Road problem",
    }
}

/// Routine roadworks and small queues are noise; only report real delays.
fn matters(cat: u32, magnitude: u32, delay_s: u32) -> bool {
    match cat {
        1 | 3 | 5 | 8 | 11 => true,
        _ => delay_s >= 300 || magnitude == 3,
    }
}

/// First line "route\tlat,lon;..." or "area\tlat,lon\tradius_m", then
/// id, category, magnitude, delay_s, road, from, to, description, line
/// Output: id, delay_min, severity(2=blocked), title, body
pub fn evaluate(s: &str) -> String {
    let mut lines = s.lines();
    let head: Vec<&str> = lines.next().unwrap_or("").split('\t').collect();
    let route = if head[0] == "route" { parse_line(head.get(1).unwrap_or(&"")) } else { vec![] };
    let area = if head[0] == "area" {
        head.get(1).and_then(|c| parse_pt(c)).zip(head.get(2).and_then(|r| r.parse::<f64>().ok()))
    } else {
        None
    };
    let mut hits: Vec<(u32, u32, String)> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    for l in lines {
        let f: Vec<&str> = l.split('\t').collect();
        if f.len() != 9 || !seen.insert(f[0]) {
            continue;
        }
        let (cat, mag, delay) =
            (f[1].parse().unwrap_or(0), f[2].parse().unwrap_or(0), f[3].parse().unwrap_or(0));
        if !matters(cat, mag, delay) {
            continue;
        }
        let line = parse_line(f[8]);
        let hit = match area {
            Some((c, r)) => line.iter().any(|&p| dist(c, p) <= r),
            None => on_route(&route, &line),
        };
        if !hit {
            continue;
        }
        let severity = if cat == 8 { 2 } else { 1 };
        let mins = (delay + 30) / 60;
        let road = if f[4].is_empty() { String::new() } else { format!(" on {}", f[4]) };
        let mut body = match (f[5].is_empty(), f[6].is_empty()) {
            (false, false) => format!("{} to {}", f[5], f[6]),
            (false, true) => f[5].to_string(),
            _ => f[7].to_string(),
        };
        if !f[7].is_empty() && body != f[7] {
            body = format!("{body}. {}", f[7]);
        }
        if mins > 0 {
            body = format!("{body}. About {mins} min delay");
        }
        hits.push((severity, mins, format!("{}\t{mins}\t{severity}\t{}{road}\t{body}", f[0], label(cat))));
    }
    hits.sort_by(|a, b| (b.0, b.1).cmp(&(a.0, a.1)));
    hits.into_iter().map(|h| h.2).collect::<Vec<_>>().join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    const ROUTE: &str = "54.9700,-1.6500;54.9700,-1.6000";
    fn run(cat: u32, delay: u32, line: &str) -> String {
        evaluate(&format!("route\t{ROUTE}\nx\t{cat}\t4\t{delay}\tA69\tA\tB\tClosed\t{line}"))
    }
    #[test]
    fn closure_on_route_same_direction() {
        assert!(run(8, 0, "54.9700,-1.6300;54.9700,-1.6200").contains("Road closed on A69"));
    }
    #[test]
    fn opposite_carriageway_and_side_road_ignored() {
        assert_eq!(run(8, 0, "54.9700,-1.6200;54.9700,-1.6300"), "");
        assert_eq!(run(8, 0, "54.9750,-1.6250;54.9650,-1.6250"), "");
    }
    #[test]
    fn minor_roadworks_ignored() {
        assert_eq!(run(9, 60, "54.9700,-1.6300;54.9700,-1.6200"), "");
    }
    #[test]
    fn area_radius() {
        let r = evaluate("area\t54.97,-1.62\t1000\ny\t1\t2\t0\t\t\t\tCrash\t54.9705,-1.6201");
        assert!(r.starts_with("y\t0\t1\tAccident"));
    }
}
