# Waywatch 0.2

Notifies you about disruption to your buses. No API key, account, coins or daily cap.

It reads the public service update pages of Go North East, Stagecoach (North East) and
Arriva, and any other https page you add in Settings.

## Build
Upload this folder's contents (including `.github`) to GitHub, open **Actions**, download
`waywatch-apk`, and install `app-debug.apk`.

## Use
Type `12, 39 and X84`, `Go North East 21` or `watch Scotswood Road`.
Then open Updates and tap **Check now**: each company shows how many notices were read.

## Limits
- You only hear about what a company posts.
- A company that builds its page with JavaScript, or redesigns it, may show
  "no notices could be read". Only Go North East's page content was checked while writing this.
- The assistant is a small rule-based engine in Rust on your phone, not a language model.
