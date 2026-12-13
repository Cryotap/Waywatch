//! Waywatch core. Everything crosses into Kotlin as UTF-8 text:
//! the request's first line is the command.
mod brain;
mod jni;
mod notices;

pub fn dispatch(req: &str) -> String {
    let (cmd, rest) = req.split_once('\n').unwrap_or((req, ""));
    match cmd {
        "chat" => brain::chat(rest),
        "evaluate" => notices::evaluate(rest),
        _ => String::new(),
    }
}
