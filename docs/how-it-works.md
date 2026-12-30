# How Warden Works

A plain breakdown of what happens on your phone when Warden is running.

## Accessibility Service

Warden runs as an Android Accessibility Service (`WardenService`) completely offline on your phone. Whenever the active app window changes or updates, Warden inspects the visible text on screen in memory and discards it right away.

To keep battery life and UI responsiveness high, `WardenService` dynamically adjusts its event subscription:
- **Screen off or locked:** pauses all accessibility event delivery (`eventTypes = 0`) so zero Binder IPC or CPU wakeups happen while you aren't using the phone.
- **No content-scanning rules active:** listens only to window transitions (`TYPE_WINDOW_STATE_CHANGED`).
- **Unlocked with active rules:** listens to window state and content changes with a `250 ms` coalescing timeout, a `350 ms` per-package content burst throttle, cached screen/lock state (zero per-event `PowerManager` IPC), and early pre-filtering before copying events or waking the background worker.

## Permanent Website Blocking

Website checks run first and stay active even if keyword blocking is paused:

- Warden loads the built-in adult domain list (46,725 domains) plus any custom lists you added.
- When a blocked domain appears in a browser (Chrome, Brave, Firefox, Edge, Samsung Internet, Opera, etc.), Warden redirects that browser straight to a local loopback (`127.0.0.1`) HTML block page showing **"You can't access this site"** right inside the browser.
- If a blocked domain appears inside a non-browser app, Warden falls back to its built-in local block screen.
- Website blocks have zero grace delay and cannot be disabled or removed inside the app.

## Keyword & Phrase Blocking

When Focus Shield is armed, Warden checks visible text against your Blocked list:

1. **Safe Phrases run first:** Any phrase in your Safe list is masked out before checking blocked words. For example, if you block `shorts` and add `basketball shorts` to Safe Phrases, pages talking about basketball shorts will not trigger a block.
2. **Match modes:**
   - **Exact word** matches standalone words or whole phrases (`magi` does not match `magic`).
   - **Anywhere** matches even inside longer words (`reel` matches inside `newsreel`).
3. **Grace Window:** By default Warden waits 2 seconds after spotting a blocked word, then re-checks the screen. If you already left or scrolled past it, nothing happens. If it is still there (or Grace is set to `0s`), Warden returns you to the home screen.

## Self-Protection

When Anti-Uninstall is enabled, Warden also watches system settings screens so you cannot impulsively tap Force Stop, Clear Data, Uninstall, turn off Accessibility, or revoke Device Admin outside the 3-minute setup window.

## Local Storage Only

All settings are saved privately on your phone (`settings.json`) and synced in-process between the UI and `WardenService`. Nothing ever leaves your device unless you export a backup file yourself.
