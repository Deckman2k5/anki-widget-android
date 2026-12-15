# AnkiDroid Review Widget

An Android home-screen widget (Jetpack Glance + Kotlin) that pulls due cards from **AnkiDroid** via `FlashCardsContract`, renders furigana (`<ruby>` and `漢字[かんじ]`), and lets you grade **Fail / Pass** (or 4-button **Again / Hard / Good / Easy**) directly on the widget without opening AnkiDroid.

## Features
- **Zero-server integration** via AnkiDroid's official `FlashCardsContract` `ContentProvider`.
- **Pass / Fail mode (default)**: **Fail** (`Again`) on the left, **Pass** (`Good`) on the right—matching AnkiDroid's layout to prevent muscle-memory mistakes.
- **4-Button toggle**: Switch per widget instance between Pass/Fail and Again/Hard/Good/Easy in the widget settings.
- **Furigana rendering**: Supports both `<ruby><rb>…</rb><rt>…</rt></ruby>` HTML and Anki bracket notation (`漢字[かんじ]`), rendered directly above kanji on the widget.
- **Deck filtering**: Study **All Decks** or pin a specific deck per widget instance.
- **Background sync**: Periodic `WorkManager` refresh plus manual refresh and Bury support.

## Setup on Device
1. Install **AnkiDroid** and enable **AnkiDroid → Settings → Advanced → Enable AnkiDroid API**.
2. Install and open **AnkiDroid Review Widget** (or add the **Anki Review** widget to your home screen).
3. Grant the `com.ichi2.anki.permission.READ_WRITE_DATABASE` permission when prompted.
4. Pick a deck (or **All Decks**), choose **Pass / Fail** or **4-Button** mode, and tap **Save & Load Reviews**.

## Build & Test
```bash
./gradlew testDebugUnitTest assembleDebug
```

## AI Usage Note

This widget is **1000%** vibecoded. 
I used Gemini Hydrogen in Google Antigravity (yes, I'm cheap).