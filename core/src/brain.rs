//! The on-device assistant: a small, narrow intent engine.
//! Input: "pending_slot\tpending_place\tmessage" (slot: "", "from" or "to")
//! Output: action, arg1, arg2, pending_slot, pending_place, reply

struct Out {
    action: &'static str,
    a: String,
    b: String,
    slot: &'static str,
    place: String,
    reply: String,
}

fn say(reply: impl Into<String>) -> Out {
    Out { action: "none", a: "".into(), b: "".into(), slot: "", place: "".into(), reply: reply.into() }
}
fn act(action: &'static str, a: &str, b: &str) -> Out {
    Out { action, a: a.into(), b: b.into(), ..say("") }
}
fn ask(slot: &'static str, place: &str, reply: String) -> Out {
    Out { slot, place: place.into(), ..say(reply) }
}

const HELP: &str = "Tell me a journey, like \"from NE1 7RU to Hexham\", or a place, like \
\"watch Gateshead\" or \"10 miles around Durham\". You can also say \"any problems?\", \
\"list\" or \"remove 2\".";

pub fn chat(input: &str) -> String {
    let mut f = input.splitn(3, '\t');
    let slot = f.next().unwrap_or("");
    let place = f.next().unwrap_or("");
    let msg = f.next().unwrap_or("").replace(['\t', '\n'], " ");
    let o = think(slot, place, &msg);
    format!("{}\t{}\t{}\t{}\t{}\t{}", o.action, o.a, o.b, o.slot, o.place, o.reply)
}

/// Lower-cased copy with identical byte offsets, so slices map back.
fn lower(s: &str) -> String {
    s.chars().map(|c| c.to_ascii_lowercase()).collect()
}

fn clean(s: &str) -> String {
    let mut t = s.trim().trim_end_matches(['.', '!', '?', ',']).trim().to_string();
    loop {
        let l = lower(&t);
        let tail = [" please", " thanks", " every day", " every morning", " each day", " daily", " for updates", " area"]
            .iter()
            .find(|x| l.ends_with(*x));
        let head = ["the ", "my house at ", "home at ", "work at "].iter().find(|x| l.starts_with(*x));
        if let Some(x) = tail {
            t.truncate(t.len() - x.len());
        } else if let Some(x) = head {
            t = t[x.len()..].to_string();
        } else {
            return t.trim().to_string();
        }
    }
}

fn after<'a>(msg: &'a str, l: &str, keys: &[&str]) -> Option<&'a str> {
    keys.iter().find_map(|k| l.find(k).map(|i| &msg[i + k.len()..]))
}

/// "from X to Y" or "to Y from X"
fn journey(msg: &str) -> Option<(String, String)> {
    let l = format!(" {}", lower(msg));
    let m = format!(" {msg}");
    let from = l.find(" from ");
    let to = from
        .and_then(|i| l[i + 6..].find(" to ").map(|j| i + 6 + j))
        .or_else(|| l.find(" to "));
    let (i, j) = (from?, to?);
    let (a, b) = if i < j { (&m[i + 6..j], &m[j + 4..]) } else { (&m[i + 6..], &m[j + 4..i]) };
    let (a, b) = (clean(a), clean(b));
    (!a.is_empty() && !b.is_empty()).then_some((a, b))
}

fn faq(l: &str) -> Option<&'static str> {
    // Whole words only, so "Freeman Road" is not a question about price.
    let padded: String = format!(" {} ", l.replace([',', '?', '.'], " "));
    let has = |w: &[&str]| w.iter().any(|x| padded.contains(&format!(" {x} ")));
    Some(if has(&["how often", "when do you check", "how frequently"]) {
        "I check in the background during the hours set in Settings, every 30 minutes by default. \
If your routes need several requests each, I space checks out to stay within the free allowance."
    } else if has(&["free", "cost", "coin", "coins", "pay", "subscription"]) {
        "No coins and no subscription. I run on your phone. Traffic data needs a free TomTom key."
    } else if has(&["data", "where do you get", "source", "tomtom"]) {
        "Incidents and routes come from TomTom, UK postcodes from postcodes.io. The thinking happens on your phone."
    } else if has(&["private", "privacy", "track"]) {
        "Your list and chat stay on this phone. Place names, coordinates and map areas are sent to TomTom \
(postcodes to postcodes.io) to look up traffic."
    } else if has(&["what do you check", "what can you", "what kind", "what do you do", "who are you", "help", "how do i"]) {
        "I watch for road closures, accidents, flooding, ice and delays of 5 minutes or more on your routes and places."
    } else {
        return None;
    })
}

fn think(slot: &str, place: &str, msg: &str) -> Out {
    let msg = msg.trim();
    let l = lower(msg.trim_end_matches(['.', '!', '?']));
    if l.is_empty() {
        return say(HELP);
    }
    if ["cancel", "never mind", "nevermind", "stop"].contains(&l.as_str()) {
        return say("OK, cancelled.");
    }
    if ["help", "hi", "hello", "hey"].contains(&l.as_str()) {
        return say(HELP);
    }
    if ["list", "show list", "my list", "my routes", "show my routes", "saved"].contains(&l.as_str()) {
        return act("list", "", "");
    }
    for k in ["remove ", "delete ", "forget ", "stop watching "] {
        if l.starts_with(k) {
            return act("remove", &clean(&msg[k.len()..]), "");
        }
    }
    if let Some((a, b)) = journey(msg) {
        return act("route", &a, &b);
    }
    if ["any problem", "any issue", "any traffic", "any delay", "check now", "check my", "what's the traffic",
        "whats the traffic", "how's the traffic", "hows the traffic", "is it clear"]
        .iter()
        .any(|k| l.contains(k))
    {
        return act("check", "", "");
    }
    let command = ["watch ", "add ", "monitor "].iter().any(|k| l.starts_with(k));
    if let Some(r) = faq(&l).filter(|_| !command) {
        return say(r);
    }
    // "10 miles around Durham"
    let words: Vec<&str> = l.split_whitespace().collect();
    for (i, w) in words.windows(3).enumerate() {
        let unit = if w[1].starts_with("mile") { 1609.0 } else if w[1] == "km" { 1000.0 } else { continue };
        if let (Ok(n), "of" | "around" | "from") = (w[0].parse::<f64>(), w[2]) {
            let rest = msg.split_whitespace().skip(i + 3).collect::<Vec<_>>().join(" ");
            if !rest.is_empty() {
                return act("area", &clean(&rest), &format!("{}", (n * unit) as u32));
            }
        }
    }
    let area_keys = [
        "watch ", "monitor ", "keep an eye on ", "updates for ", "updates from ", "updates about ",
        "updates around ", "updates in ", "alerts for ", "alerts in ", "traffic in ", "traffic around ",
        "add ",
    ];
    if let Some(p) = after(msg, &l, &area_keys) {
        let p = clean(p);
        let vague = ["a place", "a new place", "new place", "place", "a route", "a new route", "a journey", "a new journey"];
        if vague.contains(&lower(&p).as_str()) {
            return say(HELP);
        }
        if !p.is_empty() {
            return act("area", &p, "8000");
        }
    }
    // Half a journey: remember it and ask for the other end.
    let padded = format!(" {l}");
    let m = format!(" {msg}");
    if let Some(i) = padded.find(" from ") {
        let a = clean(&m[i + 6..]);
        return ask("to", &a, format!("Where are you heading from {a}? (or \"watch {a}\" for just that area)"));
    }
    if let Some(i) = ["going to ", "heading to ", "drive to ", "travel to ", "get to ", "commute to "]
        .iter()
        .find_map(|k| padded.find(k).map(|i| i + k.len()))
    {
        let b = clean(&m[i..]);
        return ask("from", &b, format!("Where are you setting off from to get to {b}?"));
    }
    if !slot.is_empty() && !msg.ends_with('?') {
        let p = clean(msg);
        return if slot == "from" { act("route", &p, place) } else { act("route", place, &p) };
    }
    if looks_like_postcode(&l) {
        return ask("to", msg, format!("Where are you heading from {msg}? Or say \"watch {msg}\"."));
    }
    say(format!("I only deal with roads and traffic on your journeys. {HELP}"))
}

fn looks_like_postcode(s: &str) -> bool {
    let c: String = s.chars().filter(|c| !c.is_whitespace()).collect();
    let b = c.as_bytes();
    (5..=7).contains(&b.len())
        && b[0].is_ascii_alphabetic()
        && b[b.len() - 3].is_ascii_digit()
        && b[b.len() - 2..].iter().all(u8::is_ascii_alphabetic)
}

#[cfg(test)]
mod tests {
    use super::*;
    fn run(slot: &str, place: &str, m: &str) -> Vec<String> {
        chat(&format!("{slot}\t{place}\t{m}")).split('\t').map(String::from).collect()
    }
    #[test]
    fn journeys() {
        for m in [
            "from NE1 7RU to Hexham",
            "I drive from NE1 7RU to Hexham every day.",
            "Add a route to Hexham from NE1 7RU please",
            "I want to go from NE1 7RU to Hexham",
        ] {
            assert_eq!(run("", "", m)[..3], ["route", "NE1 7RU", "Hexham"], "{m}");
        }
    }
    #[test]
    fn areas() {
        assert_eq!(run("", "", "watch Gateshead")[..3], ["area", "Gateshead", "8000"]);
        assert_eq!(run("", "", "10 miles around Durham")[..3], ["area", "Durham", "16090"]);
        assert_eq!(run("", "", "Can I get updates for the Coast Road?")[..2], ["area", "Coast Road"]);
    }
    #[test]
    fn follow_up() {
        let q = run("", "", "I'm going to Hexham");
        assert_eq!((q[3].as_str(), q[4].as_str()), ("from", "Hexham"));
        assert_eq!(run("from", "Hexham", "Newburn")[..3], ["route", "Newburn", "Hexham"]);
    }
    #[test]
    fn commands_and_questions() {
        assert_eq!(run("", "", "any problems today?")[0], "check");
        assert_eq!(run("", "", "remove 2")[..2], ["remove", "2"]);
        assert!(run("", "", "is it free?")[5].contains("No coins"));
        assert!(run("", "", "write me a poem")[5].contains("only deal with roads"));
        assert!(run("", "", "café ☕ to")[0] == "none");
        assert_eq!(run("", "", "watch Freeman Road")[..2], ["area", "Freeman Road"]);
        assert_eq!(run("", "", "can you watch Freeman Road?")[..2], ["area", "Freeman Road"]);
        assert_eq!(run("", "", "add a new place")[0], "none");
        assert!(run("", "", "where do you get your data from?")[5].contains("TomTom"));
    }
}
