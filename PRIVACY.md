# Privacy Policy & Terms of Use

Last updated: December 2026

Warden is a free, open-source Android app built to help people stick to strict content and website boundaries. Before installing or using Warden, please read this page carefully.

## Privacy Policy

- **Completely offline, no external servers:** Warden has no backend server, no accounts, no ads, no analytics, and no crash trackers. It never connects to any external server. Android's `INTERNET` permission is requested solely so Warden can serve a local loopback (`127.0.0.1`) HTML page on your phone, allowing your browser to display the "You can't access this site" block screen directly inside the browser.
- **How Accessibility permission is used:** Android's Accessibility Service lets Warden read visible text in your active app so it can check for your blocked words and blocked website domains. That text is checked strictly in your phone's temporary memory and discarded right away. Nothing you view or type is ever recorded, logged, saved to disk, or sent anywhere.
- **Local storage only:** Your blocked words, safe phrases, custom website lists, password hash, and preferences stay in private storage on your own phone. They only leave your device if you manually export a JSON backup file.

## Important Risks & Trade-Offs

Warden is intentionally strict. Make sure you are comfortable with these realities before turning protections on:

1. **System-wide keyword blocking can interrupt everyday tasks:** Blocked words apply across all apps on your phone. If you block a common or broad word and that word appears on a job application, university or government form, medical portal, banking page, or work email, Warden will kick you out of that screen. Choose specific words carefully, use **Safe Phrases** for legitimate exceptions, and test new words with a 2–5 second **Grace Window** first.
2. **Website blocks are permanent:** The built-in adult website list (46,000+ domains) and any custom website or list you add are always on and cannot be disabled or deleted inside the app.
3. **Anti-Uninstall is hard to undo:** If you enable Device Administrator / Anti-Uninstall protection and forget your Settings Password, normal uninstalling will be blocked. Recovering your phone will require deliberate steps such as Android Safe Mode or ADB from a computer.

## Terms of Use, No Warranty & Disclaimer of Liability

Warden is provided free of charge under the MIT License, strictly **"AS IS"** and **"AS AVAILABLE"**, with no warranty of any kind, express or implied (including fitness for a particular purpose or non-infringement).

**You install, configure, and use Warden entirely at your own risk.** To the fullest extent permitted by applicable law, the author and contributors are **never liable** for any direct, indirect, incidental, special, consequential, or punitive damages arising out of or related to your use of or inability to use Warden. This includes, without limitation:

- Being locked out of the app or having difficulty uninstalling it
- Interrupted job, school, financial, medical, or government applications and forms
- Missed deadlines, lost work, or lost data
- Blocked access to websites, apps, or device settings
- Battery, performance, or compatibility issues on any Android device or OS version

By checking the consent box in the app or using Warden, you agree to these terms and accept full responsibility for everything that happens on your device.
