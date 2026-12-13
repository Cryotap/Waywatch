//! Flat-earth geometry, accurate enough at road-trip scale.
pub type Pt = (f64, f64); // lat, lon

const M_PER_DEG: f64 = 111_320.0;

pub fn parse_pt(s: &str) -> Option<Pt> {
    let (a, b) = s.trim().split_once(',')?;
    Some((a.parse().ok()?, b.parse().ok()?))
}

pub fn parse_line(s: &str) -> Vec<Pt> {
    s.split(';').filter_map(parse_pt).collect()
}

/// Metres east/north of `o`.
pub fn xy(o: Pt, p: Pt) -> (f64, f64) {
    ((p.1 - o.1) * M_PER_DEG * o.0.to_radians().cos(), (p.0 - o.0) * M_PER_DEG)
}

pub fn dist(a: Pt, b: Pt) -> f64 {
    let (x, y) = xy(a, b);
    x.hypot(y)
}

/// Distance from p to segment a-b, in metres.
pub fn seg_dist(p: Pt, a: Pt, b: Pt) -> f64 {
    let (ax, ay) = xy(p, a);
    let (bx, by) = xy(p, b);
    let (dx, dy) = (bx - ax, by - ay);
    let l2 = dx * dx + dy * dy;
    let t = if l2 == 0.0 { 0.0 } else { (-(ax * dx + ay * dy) / l2).clamp(0.0, 1.0) };
    (ax + t * dx).hypot(ay + t * dy)
}

/// Douglas-Peucker without recursion.
pub fn simplify(pts: &[Pt], tol: f64) -> Vec<Pt> {
    if pts.len() < 3 {
        return pts.to_vec();
    }
    let mut keep = vec![false; pts.len()];
    keep[0] = true;
    keep[pts.len() - 1] = true;
    let mut stack = vec![(0, pts.len() - 1)];
    while let Some((s, e)) = stack.pop() {
        let (mut worst, mut at) = (0.0, 0);
        for i in s + 1..e {
            let d = seg_dist(pts[i], pts[s], pts[e]);
            if d > worst {
                (worst, at) = (d, i);
            }
        }
        if worst > tol {
            keep[at] = true;
            stack.push((s, at));
            stack.push((at, e));
        }
    }
    pts.iter().zip(keep).filter(|(_, k)| *k).map(|(p, _)| *p).collect()
}

pub fn simplify_cmd(s: &str) -> String {
    simplify(&parse_line(s), 15.0)
        .iter()
        .map(|p| format!("{:.5},{:.5}", p.0, p.1))
        .collect::<Vec<_>>()
        .join(";")
}

#[derive(Clone, Copy)]
struct Box4 {
    s: f64,
    w: f64,
    n: f64,
    e: f64,
}

impl Box4 {
    fn at(p: Pt) -> Self {
        Box4 { s: p.0, w: p.1, n: p.0, e: p.1 }
    }
    fn add(mut self, p: Pt) -> Self {
        self.s = self.s.min(p.0);
        self.w = self.w.min(p.1);
        self.n = self.n.max(p.0);
        self.e = self.e.max(p.1);
        self
    }
    fn padded(self, m: f64) -> Self {
        let dlat = m / M_PER_DEG;
        let dlon = dlat / self.n.to_radians().cos();
        Box4 { s: self.s - dlat, w: self.w - dlon, n: self.n + dlat, e: self.e + dlon }
    }
    fn km2(self) -> f64 {
        let h = (self.n - self.s) * M_PER_DEG;
        let w = (self.e - self.w) * M_PER_DEG * self.s.to_radians().cos();
        h * w / 1e6
    }
    /// TomTom order: minLon,minLat,maxLon,maxLat
    fn fmt(self) -> String {
        format!("{:.5},{:.5},{:.5},{:.5}", self.w, self.s, self.e, self.n)
    }
}

/// Cover a route with boxes under TomTom's 10,000 km2 limit.
pub fn tiles(pts: &[Pt]) -> Vec<String> {
    const MAX: f64 = 9_000.0;
    // Fill long gaps so one segment can never exceed a box on its own.
    let mut dense: Vec<Pt> = Vec::new();
    for &p in pts {
        if let Some(&q) = dense.last() {
            let steps = (dist(q, p) / 5_000.0).ceil() as usize;
            for i in 1..steps {
                let t = i as f64 / steps as f64;
                dense.push((q.0 + (p.0 - q.0) * t, q.1 + (p.1 - q.1) * t));
            }
        }
        dense.push(p);
    }
    let Some(&first) = dense.first() else { return vec![] };
    let mut out = Vec::new();
    let mut cur = Box4::at(first);
    let mut prev = first;
    for &p in &dense[1..] {
        if cur.add(p).padded(300.0).km2() > MAX {
            out.push(cur.padded(300.0).fmt());
            cur = Box4::at(prev);
        }
        cur = cur.add(p);
        prev = p;
    }
    out.push(cur.padded(300.0).fmt());
    out
}

/// "route\nlat,lon;..." or "area\nlat,lon\tradius_m"
pub fn tiles_cmd(s: &str) -> String {
    let (kind, data) = s.split_once('\n').unwrap_or(("", ""));
    if kind == "area" {
        let Some((c, r)) = data.trim().split_once('\t') else { return String::new() };
        let (Some(c), Ok(r)) = (parse_pt(c), r.parse::<f64>()) else { return String::new() };
        return Box4::at(c).padded(r.min(40_000.0)).fmt();
    }
    tiles(&parse_line(data)).join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn long_route_is_split_under_limit() {
        let t = tiles(&[(54.98, -1.61), (51.50, -0.12)]);
        assert!(t.len() > 1 && t.len() < 12, "{}", t.len());
        for b in t {
            let v: Vec<f64> = b.split(',').map(|x| x.parse().unwrap()).collect();
            assert!(Box4 { w: v[0], s: v[1], e: v[2], n: v[3] }.km2() < 10_000.0);
        }
    }
    #[test]
    fn simplify_drops_straight_points() {
        assert_eq!(simplify(&[(54.0, -1.0), (54.001, -1.0), (54.002, -1.0)], 15.0).len(), 2);
    }
}
