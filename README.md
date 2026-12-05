<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/warden-logo-dark.svg" />
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/warden-logo-light.svg" />
  <img alt="Warden Logo" src="docs/assets/warden-logo-light.svg" width="112" />
</picture>

# Warden

**A strict, completely offline blocker for Android.**

Warden blocks distracting words across your apps and permanently blocks adult and custom websites, with no accounts, no cloud, and zero external network traffic.

[**Download Latest APK**](https://github.com/mehad605/Warden/releases/latest) · [Screenshots](#how-it-looks) · [Read Before Installing](#read-this-before-installing) · [Setup](#how-to-install) · [Privacy & Liability](#privacy--use-at-your-own-risk)

</div>

---

## What Warden Does

Most phone blockers are too easy to switch off the second you get bored or tempted. I built Warden to be strict enough that you cannot just tap a toggle and walk around it.

- **Blocked words and phrases across apps:** Pick specific words or multi-word phrases (like `shorts`, `reels`, or `trending`). Choose **Exact word** (blocks `magi` without touching `magic`) or **Anywhere** (catches a word even inside longer text). When a match shows up on screen, Warden sends you back to your home screen.
- **Safe phrases for exceptions:** Add phrases like `basketball shorts` or common work terms so legitimate pages do not get interrupted.
- **Grace window (0 to 5 seconds):** Gives you a couple of seconds (2s by default) before Warden closes an app on a keyword match, so a word flashing by while scrolling does not kick you out right away.
- **Permanent website blocking:** Ships with a built-in list of 46,000+ adult domains, plus you can create your own lists (like Social Media or Gaming) and add any URLs you want. Once a website is on any list, it stays active permanently and cannot be turned off or deleted inside the app. Trying to open a blocked site redirects right inside your browser to a local **"You can't access this site"** page.
- **Settings password & anti-uninstall lock:** Lock pausing keyword blocking, deleting words, or changing security settings behind a local password. You can also turn on Device Admin anti-uninstall protection so you cannot casually remove the app in a weak moment.
- **Offline backups:** Export your rules to a local JSON file and import them back later without losing existing rules.

---

## How It Looks

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/assets/screenshots/dashboard.png" alt="Warden unified dashboard" width="210" /><br /><sub>Unified Dashboard</sub></td>
    <td align="center"><img src="docs/assets/screenshots/websites.png" alt="Permanent website lists" width="210" /><br /><sub>Permanent Website Lists</sub></td>
    <td align="center"><img src="docs/assets/screenshots/blocked-site.png" alt="Local blocked site page" width="210" /><br /><sub>Local Block Screen</sub></td>
    <td align="center"><img src="docs/assets/screenshots/security.png" alt="Security and backups" width="210" /><br /><sub>Locks &amp; Backups</sub></td>
  </tr>
</table>
</div>

---

## Read This Before Installing

Please take a minute to read this before you install Warden. The whole point of this app is that it is strict and hard to bypass, and that comes with real trade-offs:

1. **Blocked words work everywhere on your phone, not just social media.**
   If you block a common or broad word and that word happens to show up somewhere important, Warden will still kick you out of that screen. For example, if you are filling out a job application, a university or government form, a medical questionnaire, a banking page, or reading a work email and one of your blocked words appears on the page (like blocking "bet" with an Anywhere rule and running into the word "between", or blocking "shorts" while looking at clothing or financial terms like "short-term"), Warden can close the page right in the middle of what you are doing.
   - **Tip:** Be picky with the words you block, prefer **Exact word** over **Anywhere** unless you really need it, add **Safe Phrases** for legitimate terms you run into, and test new words with a 2 to 5 second **Grace Window** before setting it to 0s.
2. **Website blocks are permanent.**
   The built-in Adult Sites list and any custom website or list you add cannot be switched off, paused, or removed inside the app. Even if you pause keyword blocking, blocked websites stay blocked. Double-check a domain before you add it.
3. **Anti-Uninstall is intentionally difficult to undo.**
   If you turn on Anti-Uninstall (Device Admin) and forget your Settings Password, you will not be able to uninstall Warden the normal way. Only enable it after you have tested your rules for a few days and saved your password somewhere safe.

---

## How to Install

1. Download **`Warden-vX.Y.Z.apk`** from [**GitHub Releases**](https://github.com/mehad605/Warden/releases/latest) (works on Android 8.0 and newer).
2. Open the downloaded APK and allow installing from unknown sources if Android asks.
3. Launch **Warden**, read and accept the Privacy Policy, Risks, and Terms of Use.
4. Follow the short in-app guide to enable **Warden** under **Settings -> Accessibility**.
5. Add a few blocked words and safe phrases, try it for a day or two, and only then set a Settings Password or enable Anti-Uninstall if you want stricter lock-in.

---

## Privacy & Use at Your Own Risk

- **Completely offline:** Warden has no server, no account, no ads, and no analytics, and never sends anything over the internet. Android's `INTERNET` permission is only used locally on `127.0.0.1` so your browser can show the local block page inside the browser.
- **Screen text stays on your phone:** Accessibility permission is only used in memory on your device to check for your blocked words and domains. Nothing is recorded, logged, or uploaded anywhere.
- **No warranty and zero liability:** Warden is free, open-source software provided "as is". By installing or using it, you agree to the full [Privacy Policy & Terms of Use](PRIVACY.md) and accept that you are using it completely at your own risk. I am not legally liable for lockouts, difficulty uninstalling, interrupted forms or applications, missed deadlines, lost data, or anything else that happens to your phone or accounts.

---

## Emergency Uninstall

I intentionally do not put copy-paste bypass commands in this README because making removal take real effort is part of why Warden works.

You still own your phone, though. If you forget your password and genuinely need to remove Warden:

1. **Android Safe Mode:** Restart your phone into Safe Mode (which temporarily pauses third-party Accessibility Services), turn off Warden under **Settings -> Security -> Device admin apps**, and uninstall it normally.
2. **Using a computer (ADB):** Connect your phone with USB Debugging enabled and look up how to clear enabled accessibility services via ADB, then deactivate Device Admin in Settings and uninstall `com.warden.app`.

---

## More Docs & Source Code

- [Privacy Policy & Terms of Use](PRIVACY.md)
- [How Warden Works](docs/how-it-works.md)
- [Anti-Uninstall Guide](docs/anti-uninstall.md)
- [Settings & Backup Reference](docs/configuration.md)
- Want to build from source or contribute? Check out [DEVELOPERS.md](DEVELOPERS.md) and [CONTRIBUTING.md](CONTRIBUTING.md).

Licensed under the [MIT License](LICENSE).
