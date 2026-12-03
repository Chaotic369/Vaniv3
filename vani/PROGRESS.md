# Vani – progress

Legend: [x] written, [ ] not done. **Nothing here has been compiled or run** (the authoring environment could not reach Google's Maven repo). First step on your machine: `./gradlew assemblePersonalDebug` and fix any compile errors.

- [x] Project skeleton, Gradle wrapper 8.11.1, version catalog, flavors `play` / `personal`, CI workflow
- [x] Data: models, Room (apps, actions, aliases, runs), DataStore settings, Keystore AES-GCM for keys, JSON export/import v1
- [x] Executor: UiNode/ScreenDriver abstraction, node finder (id → text → desc → position), StepExecutor (timeout, retries, verification, cancel)
- [x] AccessibilityService: real driver, gestures, volume-key triggers
- [x] Recorder (events → steps, password fields skipped), floating bubble, review/edit/reorder/variable UI
- [x] Speech with own silence timer, controller (local intents → Gemini plan → approval → run), status pill + Stop
- [x] Wake word service (Porcupine), QS tile, assistant (VoiceInteractionService), floating button
- [x] Gemini client: ListModels, Save & test, plan JSON, function-calling chat, plan validator
- [x] UI: Home (rings, wave grid), Actions, Chat, Settings (collapsible, model dropdown, permissions checklist)
- [x] Unit tests: input substitution, intent matching, plan validation, safety, executor with fake tree
- [ ] Compile + fix errors (needs your machine / CI)
- [ ] Real-device test checklist run (see README)
- [ ] App icon is a placeholder vector; no adaptive icon
- [ ] Permissions not implemented (no feature uses them): SMS, call log, media, camera, location, nearby, calendar, notification access, DND, system settings, usage access, exact alarms
- [ ] Swipe and Back are not captured by the recorder (Android doesn't deliver them as events); add them by hand in the editor

## Round 2 (after first device run)
- [x] Fixed crash on every command: unescaped `{`/`}` in regexes (Android's ICU regex rejects them)
- [x] Controller now catches unexpected errors and shows them instead of crashing
- [x] Fixed invisible text (no Surface => black default content colour) and white chips/"Granted" pills (alpha bug)
- [x] Added RecognitionService `<queries>` (speech availability on Android 11+)
- [x] Bundled original HTML demo (assets + design/) with an in-app preview (Settings > UI demo)

## Round 3
- [x] UI moved to HTML in a WebView + native JSON bridge (WebBridge.kt); custom UI file override; browser preview mode
- [ ] Compose screens (ui/*.kt) now unused; can be deleted once the HTML UI is confirmed on device

## Fix port (automation fallbacks)
Ported from `Vani_Whole_Android_Project` (package `com.example.voiceassistant`) into `com.vani.app.executor`:
- `Automation.kt`: `IntentBypass` (open URL / web search by Intent), `ClipboardPaste`, `ScreenOcr` (screenshot + ML Kit text recognition).
- `SET_TEXT` now focuses and taps the field first, then falls back to clipboard paste if `ACTION_SET_TEXT` is refused.
- New step types `SUBMIT` (Enter/Search: IME action, then Search/Go button, then tap near the keyboard action key), `OPEN_URL`, `WEB_SEARCH`. Wired into the executor, plan validator, Gemini prompts and both step editors.
- `TAP`/`LONG_PRESS` fall back to OCR on a screenshot when no accessibility node matches (Android 11+, needs `canTakeScreenshot`).
- `assets/GeminiLiveToolsSchema.json` copied for reference; the main project has no Live session yet, so it is not wired in.
- Not compiled or run here (no Gradle/Maven access).

## Round 4 – Live mode upgrade (not compiled here either: run `./gradlew assemblePersonalDebug` first)
- [x] Scroll: amount, fast fling, jump to top/bottom, scroll-until-text, drags stay inside the list (no pull-to-refresh), horizontal too
- [x] Pinch / zoom (two-finger gesture, optional target), drag tool
- [x] Typing: field picked by target, else focused input, else first visible; replace/append; clear; clipboard fallback kept
- [x] Text selection: select all / range / start / end / clear, copy / cut / paste, long-press + toolbar fallback for plain text
- [x] Screen understanding: `ScreenReader` gives a numbered list (role, label, id, normalised position, focus/checked/scroll flags, keyboard + lock state), `tap_node(#)`, `look_screen` sends a real screenshot to Gemini, OCR text is added automatically on canvas/video screens
- [x] Live mode talks to the whole engine: new step types PINCH, SELECT_TEXT, GLOBAL, SYSTEM (also usable in saved actions, the editor and Gemini plans)
- [x] Phone control: lock screen (= screen off), wake screen, notifications, quick settings, power menu, screenshot; brightness, volume, mute, media keys, flashlight, DND, rotation, screen timeout, timer, alarm; Wi-Fi / Bluetooth / airplane / NFC / location via the Settings switch; open any settings page; raw `setting_put/get`
- [x] Live keeps running with the screen off (foreground mic service + partial wake lock)
- [x] Skills: `task_start` -> steps are recorded as the model works -> `save_skill` stores them as a normal Action (targets resolved from the real element: id only if unique, text only if stable, plus position) -> next time `run_skill` replays locally in one go. Catalog is injected in the Live system prompt. Failed replay returns control to the model; saving again under the same name repairs the skill. Learned skills also work from the normal voice path (IntentMatcher) and the Actions tab.
- [ ] Real-device test of: pinch on Maps, scroll-until in Settings, select range in Notes, Wi-Fi toggle on the Moto G32, screen-off Live session, save + replay of a WhatsApp message skill
- Limits you cannot get around with accessibility: a PIN/pattern lock must be unlocked by you; banking / DRM / FLAG_SECURE windows return blank screenshots; password fields are never read or typed; Android 10+ blocks apps from toggling Wi-Fi/Bluetooth directly (hence the Settings-switch route); `WRITE_SECURE_SETTINGS` needs a one-time `adb shell pm grant com.vani.app android.permission.WRITE_SECURE_SETTINGS`.

## Round 5 – Live memory, voice save, free wake word, orb overlay (NOT compiled here: run `./gradlew assemblePersonalDebug` first)
- [x] Live tasks are remembered on disk: `TaskJournal` (`live_tasks.json`) is written after every step that worked, including where it tapped (view id / text / description / position), what it typed and who it was for. It survives the session ending, a crash and a new session. `SkillTrace` now needs a Context (`SkillTrace(app)`).
- [x] New sessions start with "Recent tasks" in the system prompt (what you did, which app, for whom, saved or not), so Live no longer starts from nothing.
- [x] Voice save: `save_skill` with an empty name saves a draft immediately, Vani asks "What should I call this action?", and `rename_skill` gives it the name you say. `save_skill` also works for the newest unsaved task of an earlier session.
- [x] `repeat_task` replays a remembered task that was never saved (asks you first when it is risky, e.g. send/delete).
- [x] `task_start(goal, contact)` records who the task is for. If the model forgets task_start, your last spoken sentence becomes the goal.
- [x] Free wake word: `OpenWakeWordService` (openWakeWord, TFLite, no key). Engine switch + threshold in Settings > Wake word. Needs 3 .tflite files in `app/src/main/assets/oww/` (see README.txt there). Notification shows the live score for testing. Porcupine stays as the other engine.
- [x] Live overlay is now the Vani orb (`OrbView`, same geometry as the HTML #orb): fades in large, holds, shrinks and glides to the corner; live caption (You / Vani) beside it; reacts to mic and voice level; drag to move, tap to hide/show the caption.
- [ ] Not tested on a device. openWakeWord tensor shapes are read from the models at start; if a model differs from the reference, the notice says why.
- [ ] UI for browsing remembered tasks is not built yet (they are used by Live and visible only through Vani's answers).

## Round 6 – Live is the only engine (NOT compiled here: run `./gradlew assemblePersonalDebug` first)
- [x] Every trigger now starts Live (and ends it if it is already running): wake word (both engines), Volume Down x2, Volume Up+Down, floating button, Home mic, assistant gesture, tile. Entry point: `LiveSession.trigger(source)`.
- [x] The old non-Live path is unwired from the UI: Home typed box and the Chat tab no longer call the Gemini planner / proposal chat; they call `LiveSession.sendText`. (`Controller.handle`, `GeminiClient` plan/chat and the Compose screens are now dead code; delete them once the build passes. Tasker `RUN_ACTION` still runs a saved action directly.)
- [x] Chat tab = Live transcript: you / Vani (streams while Vani speaks) / action lines, kept across sessions. Typing starts a text-only Live session (mic off); the mic button turns the microphone on or off during a session. Chips: Search Google, Teach a task, Save as action, Earlier tasks.
- [x] Google Search is a built-in Live tool (`googleSearch` in the setup message), so questions are answered by voice without opening any app.
- [x] Screen off / locked: Live no longer presses Home at start, tells the model the screen state, and `launch_app` / `open_url` / `web_search` fail with a clear message instead of trying. Voice, Google Search, timers/alarms, flashlight, volume and calls still work.
- [ ] Device tests needed: (1) Live started by the wake word with the screen off (Android 14 may refuse a new microphone foreground service from the background; the code ignores that refusal and relies on the wake-word service keeping the mic allowed); (2) volume-key trigger with the screen off (depends on the phone); (3) `googleSearch` together with function declarations on the chosen Live model; (4) text input (`realtimeInput.text`) on the chosen Live model.
- Limits: Vani cannot enter a PIN, pattern or fingerprint, so apps cannot be driven while the phone is locked.
