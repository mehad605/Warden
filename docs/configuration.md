# Settings & Backup Reference

Every setting Warden stores locally in `filesDir/datastore/settings.json`.

## Keyword Blocker

- **Focus Shield (`keywordBlockerConfig.isActive`, default `false`):** Turns keyword and phrase scanning on or off. Permanent website blocking stays active either way.
- **Blocked words & match modes (`blockedEntries`):** Each entry stores a normalized word or phrase, whether it matches as `exact` or `contains` (Anywhere), and when it was added.
- **Safe phrases (`whitelistedKeywords`):** Phrases masked out before blocked words are checked so legitimate content (like work pages or application forms) is not blocked by mistake.

## Website Lists

- **Built-in Adult Sites:** Always on (46,725 domains). Cannot be disabled or removed.
- **Custom Website Lists (`websiteBlockerConfig.profiles`):** Any lists and domains you create are permanently active and cannot be turned off or deleted inside the app.

## Grace Window

- **`ignoreGracePeriodSeconds` (default `2`, range `0` to `5`):** How many seconds Warden waits after detecting a blocked keyword before re-checking and returning you home. Setting `0` kicks you home immediately. Blocked websites always redirect right away with `0s` delay.

## Settings Password

- **`passwordHash` (default `null`):** Stored locally as a SHA-256 hash. Must be at least 6 characters with at least one letter and one number.
- When set, it guards pausing keyword blocking, removing blocked words, adding safe phrases, weakening rules, changing the grace window, and turning off Anti-Uninstall.
- Warden cannot recover a forgotten password.

## Anti-Uninstall Protection

- **`antiUninstallEnabled` (default `false`):** Enables Device Administrator registration and settings-screen protection. See [Anti-Uninstall](anti-uninstall.md).

## Offline Backups (Export & Import)

- **Export:** Saves your words, safe phrases, website lists, and grace period to a JSON file via Android's file picker. Including your password hash is optional. Anti-uninstall is always reset to `false` in exports so importing on a new phone does not misreport Device Admin state.
- **Import (Merge-Only):** Importing a backup merges rules into your existing setup instead of wiping what you already have.
