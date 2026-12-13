//! The on-device assistant: a small, narrow intent engine.
//! Output: "action\targ\tcompany\treply"
use crate::notices::is_bus_number;

const HELP: &str = "Tell me your buses, like \"12, 39 and X84\" or \"Go North East 21\", or a street, like \
\"watch Scotswood Road\". You can also say \"any problems?\", \"list\" or \"remove 2\".";

fn out(action: &str, arg: &str, company: &str, reply: &str) -> String {
    format!("{action}\t{arg}\t{company}\t{reply}")
}
fn say(reply: &str) -> String {
    out("none", "", "*", reply)
}

fn lower(s: &str) -> String {
    s.chars().map(|c| c.to_ascii_lowercase()).collect()
}

pub fn chat(msg: &str) -> String {
    let msg = msg.replace(['\t', '\n'], " ");
    let msg = msg.trim().trim_end_matches(['.', '!']);
    let l = lower(msg.trim_end_matches('?'));
    let padded = format!(" {} ", l.replace([',', '.'], " "));
    let has = |w: &[&str]| w.iter().any(|x| padded.contains(&format!(" {x} ")));

    if ["", "help", "hi", "hello", "hey"].contains(&l.as_str()) {
        return say(HELP);
    }
    if ["list", "my list", "show list", "my buses", "saved"].contains(&l.as_str()) {
        return out("list", "", "*", "");
    }
    for k in ["remove ", "delete ", "forget ", "stop watching "] {
        if l.starts_with(k) {
            return out("remove", msg[k.len()..].trim(), "*", "");
        }
    }
    if has(&["any problems", "any issues", "any delays", "check now", "any disruption", "any diversions"]) {
        return out("check", "", "*", "");
    }
    for k in ["watch ", "monitor ", "updates for ", "alerts for "] {
        if let Some(i) = l.find(k) {
            let rest = msg[i + k.len()..].trim().trim_end_matches('?').trim();
            if buses(rest).is_none() && rest.len() > 2 {
                return out("words", rest, "*", "");
            }
        }
    }
    if let Some((list, company)) = buses(msg) {
        return out("bus", &list.join(","), company, "");
    }
    if has(&["free", "cost", "coin", "coins", "pay", "key", "limit", "subscription"]) {
        return say("Free: no key, no account, no coins and no daily cap. I read the bus companies' public updates pages.");
    }
    if has(&["where do you get", "data", "source"]) {
        return say("From the bus companies' public service update pages. You can add more pages in Settings.");
    }
    if has(&["how often"]) {
        return say("Every 30 minutes during your checking hours. You can change that in Settings.");
    }
    if has(&["what can you", "what do you", "who are you", "how do i"]) {
        return say("I watch bus company updates for your bus numbers and streets, and notify you about new ones.");
    }
    say(&format!("I only deal with disruption to your buses and streets. {HELP}"))
}

/// Bus numbers in a message made of nothing but numbers and filler words.
fn buses(msg: &str) -> Option<(Vec<String>, &'static str)> {
    let mut l = format!(" {} ", lower(msg).replace([',', '&', '.', '?', '+'], " "));
    let mut company = "*";
    for (key, name) in [("go north east", "Go North East"), ("stagecoach", "Stagecoach"), ("arriva", "Arriva")] {
        if l.contains(key) {
            l = l.replace(key, " ");
            company = name;
        }
    }
    const FILLER: [&str; 22] = [
        "and", "the", "bus", "buses", "number", "numbers", "service", "services", "add", "watch", "my", "i", "use",
        "get", "take", "catch", "please", "also", "route", "routes", "on", "no",
    ];
    let mut found = Vec::new();
    for w in l.split_whitespace() {
        if is_bus_number(w) {
            found.push(w.to_ascii_uppercase());
        } else if !FILLER.contains(&w) {
            return None;
        }
    }
    (!found.is_empty()).then_some((found, company))
}

#[cfg(test)]
mod tests {
    use super::chat;
    fn parts(m: &str) -> Vec<String> {
        chat(m).split('\t').map(String::from).collect()
    }
    #[test]
    fn bus_lists() {
        assert_eq!(parts("12, 39 and X84")[..3], ["bus", "12,39,X84", "*"]);
        assert_eq!(parts("I get the Go North East 21")[..3], ["bus", "21", "Go North East"]);
        assert_eq!(parts("add bus Q3 please")[..2], ["bus", "Q3"]);
    }
    #[test]
    fn streets_and_commands() {
        assert_eq!(parts("watch Scotswood Road")[..2], ["words", "Scotswood Road"]);
        assert_eq!(parts("can you watch Freeman Road?")[..2], ["words", "Freeman Road"]);
        assert_eq!(parts("any problems?")[0], "check");
        assert_eq!(parts("remove 2")[..2], ["remove", "2"]);
        assert!(parts("is there a limit?")[3].contains("no daily cap"));
        assert_eq!(parts("write a poem")[0], "none");
    }
}
