# Waywatch

An Android app that watches your journeys and places, and notifies you about road
closures, accidents, flooding, ice and delays that could hold you up. Great Britain only.

## Build it (GitHub, no Android Studio)
1. Create a new repository on github.com.
2. Upload **the contents** of this folder, including the hidden `.github` folder.
   From a terminal: `git init && git add . && git commit -m Waywatch && git branch -M main`
   then `git remote add origin <your repo URL> && git push -u origin main`.
3. Open the **Actions** tab, wait for "Build APK", and download `waywatch-apk`.
4. Unzip it on your phone and install `app-debug.apk`.

## First run
1. Get a free API key at https://developer.tomtom.com (no card needed).
2. In the app: menu (top left) > Settings > paste the key > Save.
3. Type `from NE1 7RU to Hexham`, `watch Gateshead` or `10 miles around Durham`.

Allow notifications, and set the app's battery use to Unrestricted for timely alerts.

## The assistant
It is a small intent engine written in Rust that runs on the phone. It is **not** a large
language model: it understands journeys, places, your list and questions about the app.
No coins, no account, no AI server.

## What leaves the phone
Place searches, route coordinates and map areas go to TomTom; full postcodes go to
postcodes.io. Your list, chat and alerts stay on the phone.

## Limits
- TomTom's free tier allows 2,500 incident checks a month. The app caps itself at 75 a day
  and checks less often if your list is long.
- Android runs background checks no more than every 15 minutes, and may delay them.
- The route watched is TomTom's suggested driving route, which may differ from yours.
- One-way matching skips problems on the opposite carriageway, so add the return journey
  separately.

## Layout
- `core/` Rust: assistant, route tiling, incident filtering, JNI bridge (no dependencies)
- `app/` Kotlin: screens, network calls, background job, notifications (no libraries)

`app/debug.keystore` is a throwaway debug signing key. Don't use it for a store release.
