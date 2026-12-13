//! Reads any bus company's updates page: HTML -> notices -> the ones you care about.

/// Plain text lines; headings are prefixed with '\u{1}'.
fn text_lines(html: &str) -> Vec<String> {
    let mut out = String::new();
    let mut rest = html;
    while let Some(i) = rest.find('<') {
        out.push_str(&rest[..i].replace(['\n', '\r', '\t'], " "));
        rest = &rest[i + 1..];
        if let Some(r) = rest.strip_prefix("!--") {
            rest = r.find("-->").map_or("", |j| &r[j + 3..]);
            continue;
        }
        let end = rest.find('>').unwrap_or(rest.len());
        let tag = rest[..end].to_ascii_lowercase();
        rest = rest.get(end + 1..).unwrap_or("");
        let name: String = tag.trim_start_matches('/').chars().take_while(|c| c.is_ascii_alphanumeric()).collect();
        // Skip content that is never a notice.
        if !tag.starts_with('/') && ["script", "style", "nav", "footer", "svg", "select", "noscript"].contains(&name.as_str()) {
            let close = format!("</{name}");
            let low = rest.to_ascii_lowercase();
            rest = low.find(&close).map_or("", |j| &rest[j..]);
            continue;
        }
        if ["h1", "h2", "h3", "h4", "h5"].contains(&name.as_str()) {
            out.push_str(if tag.starts_with('/') { "\n" } else { "\n\u{1}" });
        } else if ["p", "div", "li", "br", "tr", "article", "section", "ul"].contains(&name.as_str()) {
            // A block tag inside a heading must not split its text.
            if !out.rsplit('\n').next().is_some_and(|l| l.trim() == "\u{1}") {
                out.push('\n');
            }
        } else {
            out.push(' ');
        }
    }
    out.push_str(rest);
    let out = out
        .replace("&amp;", "&")
        .replace("&nbsp;", " ")
        .replace("&#39;", "'")
        .replace("&#x27;", "'")
        .replace("&rsquo;", "'")
        .replace("&ndash;", "-")
        .replace("&quot;", "\"");
    out.lines()
        .map(|l| l.split_whitespace().collect::<Vec<_>>().join(" "))
        .filter(|l| !l.is_empty() && l != "\u{1}")
        .collect()
}

/// One notice per heading: (title, details).
pub fn notices(html: &str) -> Vec<(String, String)> {
    let mut out: Vec<(String, String)> = Vec::new();
    let mut open = false;
    for line in text_lines(html) {
        if let Some(h) = line.strip_prefix('\u{1}') {
            out.push((h.trim().to_string(), String::new()));
            open = true;
        } else if open {
            let body = &mut out.last_mut().unwrap().1;
            if body.len() < 600 {
                if !body.is_empty() {
                    body.push(' ');
                }
                body.extend(line.chars().take(600));
            }
        }
    }
    out
}

fn words(s: &str) -> Vec<String> {
    s.split(|c: char| !c.is_alphanumeric()).filter(|w| !w.is_empty()).map(|w| w.to_ascii_uppercase()).collect()
}

/// 12, 12A, X84, Q3
pub fn is_bus_number(w: &str) -> bool {
    let digits = w.chars().filter(char::is_ascii_digit).count();
    (1..=3).contains(&digits)
        && w.len() <= 4
        && w.chars().all(|c| c.is_ascii_alphanumeric())
        && !["ST", "ND", "RD", "TH", "AM", "PM"].iter().any(|s| w.to_ascii_uppercase().ends_with(s))
}

/// Numbers that are clearly bus numbers, so "12 December" is not service 12.
fn services(text: &str) -> Vec<String> {
    const MONTHS: [&str; 12] = ["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"];
    let w = words(text);
    let mut out = Vec::new();
    let mut in_list = false;
    for (i, t) in w.iter().enumerate() {
        if ["SERVICE", "SERVICES", "BUS", "BUSES", "ROUTE", "ROUTES"].contains(&t.as_str()) {
            in_list = true;
        } else if in_list && (t == "AND" || t == "NUMBER" || t == "NUMBERS") {
        } else if in_list && is_bus_number(t) && !w.get(i + 1).is_some_and(|n| MONTHS.iter().any(|m| n.starts_with(m))) {
            out.push(t.clone());
        } else {
            in_list = false;
        }
    }
    out
}

fn matches(kind: &str, value: &str, title: &str, body: &str) -> bool {
    let all = format!("{title}\n{body}");
    if kind == "bus" {
        let n = value.to_ascii_uppercase();
        // "X84 diversion" style headings start with the number itself.
        let leads = words(title).first() == Some(&n) && n.chars().any(|c| c.is_ascii_alphabetic());
        leads || services(title).contains(&n) || services(body).contains(&n)
    } else {
        let hay = format!(" {} ", words(&all).join(" "));
        hay.contains(&format!(" {} ", words(value).join(" ")))
    }
}

/// First line: company name. Then "id\tkind\tvalue\tcompany_or_*" lines,
/// a line "=HTML=", then the page. Output: "#count" then "id\ttitle\tbody" lines.
pub fn evaluate(input: &str) -> String {
    let Some((head, html)) = input.split_once("\n=HTML=\n") else { return "#0".into() };
    let mut lines = head.lines();
    let company = lines.next().unwrap_or("");
    let found = notices(html);
    let relevant = found.iter().filter(|(t, b)| !services(t).is_empty() || !services(b).is_empty()).count();
    let mut out = vec![format!("#{relevant}")];
    for watch in lines {
        let f: Vec<&str> = watch.split('\t').collect();
        if f.len() != 4 || (f[3] != "*" && !f[3].eq_ignore_ascii_case(company)) {
            continue;
        }
        for (t, b) in &found {
            if matches(f[1], f[2], t, b) {
                out.push(format!("{}\t{t}\t{b}", f[0]));
            }
        }
    }
    out.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;
    const PAGE: &str = "<nav><h2>Services 12</h2></nav><h3><a href=x>Road closure at Scotswood Road affecting service 12</a></h3>\
<p>From 2nd to 18th December, buses use a diversion.</p><h3>Castle Hill affecting services 122 &amp; 681</h3><p>Sunday 12th December excluded.</p>\
<script>var service = 39;</script><h3>X84 diversion</h3><div>Burn Road closed until 12 December</div>";
    fn run(watch: &str) -> String {
        evaluate(&format!("Go North East\n{watch}\n=HTML=\n{PAGE}"))
    }
    #[test]
    fn matches_right_bus_only() {
        let r = run("1\tbus\t12\t*");
        assert_eq!(r.lines().count(), 2, "{r}");
        assert!(r.contains("Scotswood Road"));
        assert!(run("1\tbus\t681\t*").contains("Castle Hill"));
        assert!(run("1\tbus\tX84\t*").contains("Burn Road"));
        assert_eq!(run("1\tbus\t39\t*").lines().count(), 1);
    }
    #[test]
    fn street_words_and_company_filter() {
        assert!(run("1\twords\tscotswood road\t*").contains("service 12"));
        assert_eq!(run("1\tbus\t12\tArriva").lines().count(), 1);
    }
    #[test]
    fn counts_readable_notices() {
        assert!(run("").starts_with("#2"));
        assert_eq!(evaluate("x\n=HTML=\n<div id=app></div>"), "#0");
    }
}
