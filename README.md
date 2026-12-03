# Broly — a Jarvis for your phone

Say **"Hey Broly"** and tell it what to do. Claude runs the phone for you: it opens apps, reads the screen, taps, types and scrolls, and handles calls, SMS, WhatsApp, alarms, timers, the flashlight, volume and music.

## Build and install (about 10 minutes)

1. Install **Android Studio** (any 2024+ version) and open this `Broly` folder with **File → Open**.
2. Wait for Gradle sync to finish. It downloads everything it needs.
3. On the phone, turn on **Developer options** (Settings → About phone → tap *Build number* 7 times), then turn on **USB debugging**.
4. Plug the phone in, choose it at the top of Android Studio, and press **Run ▶**. Broly installs and opens.

You can also make an APK to share: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**. The file lands in `app/build/outputs/apk/debug/app-debug.apk`. Copy it to the phone and open it to install.

## First launch

The Setup screen walks you through 7 steps:

| Step | Why |
|---|---|
| AI key | Broly's brain. **Gemini (default, free tier):** get a key at aistudio.google.com → Get API key. **Claude (paid):** console.anthropic.com. You can switch in Settings, and the key is stored only on the phone. |
| Microphone | Hears the wake word and your commands |
| Notifications | Android requires a notification while it listens |
| Contacts, calls & SMS | "Call Mom", "text Rahul" |
| Display over other apps | The status pill, and opening apps from the background |
| Accessibility | Reading the screen and tapping/typing for you. This is what makes it a real agent |
| Battery unrestricted | Stops Android from killing it |

**If Accessibility is greyed out:** Android 13+ blocks it for apps installed outside the Play Store. Open App info, tap ⋮ (top right), choose **Allow restricted settings**, then turn Broly on under Accessibility.

On a Nothing phone, also go to Settings → Apps → Broly → Battery and choose **Unrestricted**.

The first time you turn on **Always listening**, Broly downloads a 36 MB offline voice model for the wake word. After that, listening for "Hey Broly" happens entirely on the phone.

## Ways to talk to it
- Say "Hey Broly …" (with Always listening on)
- Tap the orb in the app
- Use the **Hey Broly** Quick Settings tile (edit your Quick Settings panel to add it)
- Tap **Talk** on the notification
- Type into the command box

## Things to try
- "Open YouTube and search for lo-fi beats"
- "WhatsApp Rahul that I'm running 10 minutes late"
- "Call Mom"
- "Set an alarm for 6:30" / "Timer for 10 minutes"
- "Turn on the flashlight" / "Volume 40 percent" / "Next song"
- "Open Instagram and like the first post"
- "What's my battery?"

Say **"Hey Broly, stop"** (or "ruko") to cancel a task in the middle.

## Notes
- Cost: Gemini's free tier costs nothing, but it has daily request limits. With Claude, each command is a few paid API calls. You can switch between them in Settings.
- Broly asks before anything involving money, deleting data or posting publicly. You can change this in `Brain.kt` → `systemPrompt()`.
- The wake word is matched to sound-alikes ("brawley", "brolly", "bro lee") because "Broly" isn't an English word. You can edit the list in `WakeEngine.kt`.
- After the phone restarts, open Broly once. Android only lets an app start background listening while it is on screen.

## Code map
| File | What it does |
|---|---|
| `BrolyService.kt` | Foreground service that runs the wake word, captures the command and hands it off |
| `WakeEngine.kt` | Offline "Hey Broly" detection (Vosk) |
| `Brain.kt` | The Claude agent loop and system prompt |
| `PhoneTools.kt` | Every action Claude can take, with its schema |
| `BrolyAccessibilityService.kt` | Screen reading, taps, typing, scrolling and gestures |
| `Claude.kt` | Messages API client |
| `ui/` | Compose UI: orb, home, setup, settings |
