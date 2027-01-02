# Remmium

Lightweight Android browser powered by the system WebView. Compact controls, built-in ad blocking, private browsing, and automatic video detection with a floating download button similar to Internet Download Manager (IDM).

Android 9.0+ · Small universal APK · No native libraries

[Official website](https://dp-sys.github.io/Remmium/) · [Release notes and downloads](https://github.com/dp-sys/Remmium/releases)

## 📥 Download

<a href="https://github.com/dp-sys/Remmium/releases/latest">
  <img src="screenshots/download.webp" alt="Download Remmium APK from GitHub Releases" width="420">
</a>

[Download Remmium 1.3.3 (signed APK)](https://github.com/dp-sys/Remmium/releases/download/1.3.3/Remmium-1.3.3-release.apk) · [Latest release](https://github.com/dp-sys/Remmium/releases/latest)

Install the APK on your phone and allow installation if Android asks. Updates preserve existing browser data and settings. Android 9 (API 28) or newer and a working system WebView are required from 1.3.3. Android 8 users can still download [1.3.2](https://github.com/dp-sys/Remmium/releases/tag/1.3.2).

## What's new in 1.3.3

- Independent browser profiles with their own sessions, saved tabs, history, bookmarks, settings and downloads. Existing data stays in Main.
- Centered four-column profile chooser, custom color or photo icons, a default profile and optional startup selection.
- Optional four-digit PIN protection with retry delays, a 60-second background relock, and screenshot/Recent Apps protection.
- Profile switching restores the selected normal tab, closes private tabs and avoids accumulating empty tabs. The chooser reports WebView isolation or startup failures.
- Profile settings and a profile switcher in the menu header, with Exit, Settings and Close in the footer.
- Shared filter-list cache and no additional dependencies. Android 9+ is the minimum.

## 📱 Screenshots

<table align="center">
  <tr>
    <td align="center"><img src="screenshots/profiles.jpg" width="220" alt="Profile chooser"><br>Profile chooser</td>
    <td align="center"><img src="screenshots/1.jpg" width="220" alt="Dark home screen and shortcuts"><br>Home</td>
    <td align="center"><img src="screenshots/2.jpg" width="220" alt="Customizable menu with profile switcher"><br>Menu</td>
  </tr>
</table>

<table align="center">
  <tr>
    <td align="center"><img src="screenshots/3.jpg" width="220" alt="Video download button"><br>Video downloads</td>
    <td align="center"><img src="screenshots/4.jpg" width="220" alt="Media quality picker"><br>Quality selection</td>
  </tr>
</table>

## 🌐 Browser controls

| Control | Features |
| --- | --- |
| 🔎 Address bar | Search or enter a URL, view page title and URL, tap to edit, reload/stop, HTTPS security indicator, blocked-request count and home QR scanner. |
| ⬅️ Back / Forward | Navigate page history; exhausted Back selects an adjacent same-mode tab. |
| 🏠 Home | Open the start page; hold to focus the address bar and keyboard. |
| 🗂️ Tabs | Tap to view Normal and Incognito tabs; hold for a new tab in the current mode; swipe left/right to switch adjacent tabs. Close tabs individually or close all private tabs. |
| ☰ Menu | Tap to open the customizable paged menu; **long-press to refresh the current tab**. Swipe the menu for more actions; tap the pencil to drag or move items and save their order. |
| 🔗 Link / image | Long-press for new, background or incognito tabs, copy link/text/image address, share, download link or save image (as applicable). |

- Fresh launches reuse an unused blank tab or open one when needed, retaining earlier normal tabs. Saved tabs load on selection and recover Back history when available. Rotation and Recent Apps restore the ongoing task, including private tabs.
- Both search fields offer matching normal history, recent searches, bookmarks, shortcuts and optional live Google suggestions. The selected search engine handles submitted searches.
- Fullscreen video, file uploads, per-site camera/microphone/location prompts, HTTPS-first fallback confirmation and default-browser support.

## Profiles

- The startup chooser centers profiles in rows of up to four icons, with centered names and an Add tile. Existing installations retain browser data in Main. Create profiles from the startup chooser or Settings > Profiles, with a name of up to eight characters, color or 128 px image, and optional four-digit PIN.
- Each profile has its own cookies, logins, site data/cache, open and closed tabs, history, searches and suggestions, bookmarks/folders, shortcuts/favicons, settings, site permissions, blocked elements, filter preferences and download list. Downloaded filter-list files are shared by URL. Choose a default profile and whether to show the chooser at startup.
- Tap the profile icon/name in the menu to switch. Switching restarts the browser processes, closes the old private session and restores the chosen profile's selected normal tab. Transfers recover when you return to the profile. PIN-protected profiles relock after 60 seconds in the background and block screenshots and Recent Apps previews; five failed attempts start an exponentially increasing delay.
- Manage profiles in Settings. Changing or removing a PIN requires the old PIN. Removing a profile requires confirmation and a configured profile/default PIN, where applicable. Main, the active profile and the default cannot be removed. Public downloaded files remain available.
- Adding profiles requires a WebView that supports separate data directories. If the device cannot isolate or open a profile, Remmium displays a compatibility message. Web page autofill is disabled when multiple profiles exist.

## 🏠 Home shortcuts

- Four-column shortcut grid with circular site icons or colored initials. Tap **+** to add, tap a shortcut to open, or hold it to edit/remove. Bookmark folders and the bookmark editor can also add shortcuts.
- The small sort label and icon below **Search the web** offer **Old to new** (default, new shortcuts at the end), **New to old** and **Custom**.
- Choose **Custom**, hold and drag shortcuts to the desired positions, then tap **Done**. Order persists across restarts; newly added shortcuts append to the custom order. Shortcut backups preserve the custom arrangement.

## ☰ Menu features

| Action | Feature |
| --- | --- |
| 🔖 Bookmarks | Browse bookmark folders; add, edit, delete and add entries to home. |
| ⭐ Bookmark page | Save a page with a title, URL, folder and optional home shortcut. |
| ➕ Add shortcut | Save a home shortcut; sorting and custom drag order are available on Home. |
| 📥 Downloads | Manage active, queued, paused, failed and completed transfers. |
| 🕘 History | Browse normal history and clear browsing data. |
| 📤 Share | Share the current page URL. |
| ▦ Share url qr | Generate a large offline QR code for the current page URL. |
| 📋 Copy link | Copy the current URL. |
| 🔍 Find | Find text in the page with previous/next match navigation. |
| 📷 Scan QR | Scan, tap to focus, then Cancel, Copy or Open the result. If camera access is denied, retry or use App info to grant it. |
| 🕶️ Incognito | Start a private session or close all private tabs. |
| 🎚️ Site settings | Per-site ad-blocking and dark-content opt-outs, desktop mode. |
| 🚫 Block element | Tap an element, Widen/Narrow the selection, Preview, Block or Cancel. Tap the **☰** handle beside Cancel to move controls between the top and bottom of the page. |
| 🧱 Blocked elements | View and undo saved element rules for the current site. |
| 🖥️ Desktop | Toggle desktop mode for the current site. |
| 🧹 Clear data | Select browsing data to clear and a history time range. |
| 🛡️ Filters | Manage ad-block filter lists and updates. |
| 🎬 Media | Open the media picker for detected playback/request sources. |
| 📑 New tab | Open a new tab in the current mode. |
| ↩️ Reopen closed tab | Reopen up to ten recently closed normal tabs, including Back history where available. |
| Exit / Settings / Close | Fixed footer for Exit, Settings and Close. |

Menu layout is customizable from 1–3 rows and 3–5 columns (default 2 × 5). Long-press the Menu button itself to refresh.

## ⚙️ Settings features

| Section | Options |
| --- | --- |
| Profiles | Add, edit, remove, PIN, default profile and startup chooser. |
| 🎨 Appearance | Theme (Follow system, Light, Dark), Dark web content (shown with Dark), 13 launcher icons, menu rows/cols, default zoom 50–150% with reset to 100%. |
| 🔎 General | Google, DuckDuckGo, Bing, Brave or custom search URL; Google suggestions (Normal, default on); Google suggestions (Incognito, default off); Media grabber and Request sites in English (default on). |
| 🔒 Privacy | Allow links to open other apps (default off); Ad blocking and Block popups and automatic redirects (default on); Keep history for 30 days, 90 days (default), 1 year or Forever. Existing installations confirm their retention limit before first cleanup. |
| 📥 Downloads | Download threads 1–16 (default 4), simultaneous downloads 0–10 (0 unlimited, default 3), global speed limit in KB/s (0 off), Download folder (Downloads or system folder picker). |
| 🕶️ Incognito privacy | Optional device-local Incognito lock using Android biometric or screen lock authentication. |
| 🌐 Browser | Set as default browser, Filter lists, Clear browsing data, Reset site permissions, App permissions (opens Android App info). |
| 💾 Backup | Export backup and Restore backup with independently selectable categories. |
| ℹ️ About | Developer, installed version, GitHub profile and Update settings. |

### 🔔 Android permissions

Camera (QR and websites), microphone, location, notifications and legacy storage access are requested as needed. If access is denied, retry the feature. If Android stops showing the permission prompt, tap **App info** or open **Settings → Apps → Remmium → Permissions**, select the permission and allow access. Notifications can also be enabled in App info → Notifications. Downloads can continue with notifications disabled. Site permission decisions can be reset separately in Settings.

### 🔄 App updates

**Settings → About → Update** offers Daily (default, each app open), Once a week or Once a month checks, plus Check for update and Update now. Automatic checks run on app open when due and pause during incognito. A new release displays an alert and a notification when permitted. Ignore today suppresses automatic alerts until tomorrow; Update opens the update page. Update now downloads the signed APK to public Downloads and opens Android's installer. If installation permission is denied, the APK is retained with permission guidance.

## 🎬 Media and downloads

- Play a video on a supported site. A tiny floating download icon follows the latest played video, including paused playback, embedded players and fullscreen. Drag it horizontally to uncover player controls; tap to open the loading-first picker. **Media** in the menu also lists detected sources.
- Choose a filename, available resolution, codec, audio track and subtitles where available. Sizes are exact when known, approximate (≈) when estimated, or unknown. Download ordinary files, progressive MP4/WebM, HLS/DASH, audio and supported blob media, or Record/Stop supported live streams. Compatible audio/video tracks are merged without re-encoding; usable source files are retained if merging fails.
- Parallel Range downloads use one temporary file with durable checkpoints, single-connection fallback, original-link recovery and supported WebView fallback for certain HTTP errors. HLS/DASH segments transfer in parallel. Existing download links and request context are reused where available.
- Downloads continue in the background; the manager displays live speed, progress, downloaded/total size, inline pause/resume/record-stop, pause all/resume all, retry, Refresh link from page, open, share, rename and delete. Transfers persist across restart and pause when offline or short on storage. Free space is checked before starting. Completed transfers display actual output sizes.
- DRM-protected streams and YouTube downloads are unsupported. Playback detection, codec support and WebView fallback vary by website/device.

## 🛡️ Ad blocking and page appearance

- EasyList, AdGuard filters 2 and 11, and uBlock Origin filters are included. Supported ABP rules block network/service-worker requests and hide elements, with lazy rule compilation and a blocked-request counter.
- Add custom filter URLs (including GitHub text links), toggle/remove lists and update manually. New lists fetch their initial rules automatically. Optional Auto update on launch is off by default; the last good rules are kept if an update fails.
- Block element provides selectable, adjustable, previewable per-site rules with movable controls. Blocked elements lets you undo them. Site settings controls ad blocking, dark content and desktop mode per site.
- Dark web content follows the browser theme, respects authored dark pages, preserves media colors and suspends darkening during fullscreen video. English-language requests use English preferences; websites can still choose their language.

## 🕶️ Privacy and recovery

- Normal and Incognito tab sets coexist with separate counts and a purple private indicator. Private history, search terms and form learning are suppressed; private task recovery uses encrypted Android task state. Cookies and storage are isolated where supported and cleared when the private session ends. Older WebViews use a separate or restricted private mode.
- Enable Incognito lock to authenticate on returning to private pages after switching modes or leaving the app. Android biometrics or device credentials unlock it. Normal tabs remain accessible, and private sessions can be closed from the lock screen. Enabling/disabling requires authentication.
- Local suggestions remain available in both modes. Live Google suggestions send typed text to Google without browser cookies or credentials when enabled, with memory-only results scoped to the active input. Private searches are excluded from saved history and backups.
- Private downloads save explicitly requested files, with private-session-scoped transfer records and no completed private history.
- Clear browsing data by type (history, cookies, cache, site storage, form/site permissions or all supported WebView data). History ranges are Last hour, Last 24 hours, Last 7 days and All time; WebView data clearing is all-time. Clearing browsing data also clears saved Back states and recently closed tabs.

## 💾 Backup and restore

Export selected Settings, Bookmarks, Shortcuts, Filter list URLs, Blocked elements or History to JSON. History is unchecked by default. Restore imports included categories, supports older backups and respects history retention. Cookies, incognito data, device permissions and the device-local incognito lock are excluded.

## 🛠️ About and development

Developed by [Mariappan](https://github.com/dp-sys). Build with JDK 21, Android SDK 37.2 and the Gradle wrapper.

```powershell
.\gradlew.bat -q assembleDebug
.\gradlew.bat -q assembleRelease
```

On macOS/Linux, use `./gradlew`. Release signing uses local signing properties and a private keystore; back up both securely. APKs are delivered in the git-ignored `dist/` folder.

[Specification](SPEC.md) · [Agent instructions](AGENTS.md) · [Progress](docs/PROGRESS.md) · [Manual testing](docs/TESTING.md)
