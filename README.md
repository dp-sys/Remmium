# Remmium

Remmium is a lightweight Android browser with a compact interface, video and file downloads, ad blocking and private browsing. It uses your device's system WebView and runs on Android 8.0 or newer.

**Automatic video detection with a floating download button over playing video, similar to Internet Download Manager (IDM).**

## Download

<a href="https://github.com/dp-sys/Remmium/releases/latest">
  <img src="screenshots/download.webp" alt="Download Remmium APK from GitHub Releases" width="420">
</a>

[Latest release](https://github.com/dp-sys/Remmium/releases/latest)

## Screenshots

<table>
  <tr>
    <td><img src="screenshots/1.jpg" alt="Home screen"></td>
    <td><img src="screenshots/2.jpg" alt="Customizable menu"></td>
  </tr>
  <tr>
    <td><img src="screenshots/3.jpg" alt="Video download button"></td>
    <td><img src="screenshots/4.jpg" alt="Media quality picker"></td>
  </tr>
</table>

## Get started

1. Download the signed release APK and open it on your Android device. Allow installation from the app you opened it with if Android asks.
2. Open Remmium and type a website or search term in the address bar or home search box.
3. Open the menu and choose **Settings** to change your search engine, theme, browser icon or download preferences. Choose **Set as default browser** if you want links from other apps to open in Remmium.

Updates install over the existing signed version and retain settings, bookmarks, history and downloads.

## App updates

Open **Settings → About → Update** to check the installed version against the latest GitHub release. Choose **Daily** (default, every app open), **Once a week** or **Once a month**. Automatic checks run on app open in normal browsing when due. Incognito suspends checks and update popups.

When a newer release is available, Remmium shows an update notification (if permitted) and a popup. Choose **Ignore today** to suppress automatic alerts until tomorrow. Manual **Check for update** remains available. Tap **Update** to open the update settings, then **Update now** to download the signed APK to Downloads and launch Android's installer. If permission to install apps is unavailable, the APK remains in Downloads and Remmium explains how to allow installation.

## Browsing and tabs

- Use the compact bottom bar for Back, Forward, Home, Tabs and Menu. The address bar shows the page title and URL. Tap it or long-press Home to edit the URL. Both search fields suggest matching normal history, recent searches, bookmarks and shortcuts, followed by live Google search suggestions when connected and enabled. Selecting a search suggestion uses your chosen search engine.
- Tap the tab count to see Normal and Incognito tabs. Titles and URLs each occupy a single line. Long-press the count for a new tab or swipe left/right to switch between adjacent tabs. Closing a tab or reaching the end of its Back history selects an adjacent tab in the same mode, opening a fresh tab when needed.
- A fresh launch opens a new blank tab and keeps previous tabs in the tab list. Saved tabs load only when selected. Return through Recent Apps or rotate the screen to resume the active tab. Normal tabs retain their Back history when WebView state is available.
- Use **Reopen closed tab** in the menu or normal tab list to reopen the last closed normal tab, up to ten recent closures. Clearing browsing data also clears saved Back history and closed tabs.
- Swipe the menu to reveal more actions. Tap the pencil to reorder them, and adjust the rows and columns in Settings. Use **Exit** to close the browser.
- Long-press a link to open it in a new, background or incognito tab, copy its address or text, share it or download it. Long-press an image to open, save, copy its address or share it. New tabs opened in incognito stay private.
- Use **Find**, **Desktop**, **Site settings**, **Share** or **Copy link** in the menu. Remmium supports fullscreen video, file uploads, site permission prompts and HTTPS-first navigation. Popup and automatic redirect blocking, links to other apps and English-language requests are configurable.

## Private browsing

- Tap **Incognito** in the menu to start a private session. Tap it again to close all private tabs, or use the Incognito section of the tab sheet to manage them individually.
- Private tabs have a purple indicator and can use normal browsing suggestions and live Google suggestions. When online suggestions are enabled, Google receives the text you type, including in incognito. Remmium sends these suggestion requests without cookies, keeps results in the current input only, and excludes private searches and browsing from saved history, other tabs' suggestions and form learning. Cookies and storage are isolated where the WebView supports it, and ending the session clears its private data. Private downloads save the requested files without leaving completed download history.
- For extra privacy, set an Android screen lock, then choose **Settings → Incognito lock** and confirm. Remmium locks private pages when you switch to normal tabs or leave the app. Unlock with your Android fingerprint/compatible biometric or screen PIN, pattern or password. Older Android versions use the screen lock. You can return to normal tabs or close all private tabs from the lock screen. Turning the lock off also requires Android authentication.
- Use **Clear browsing data** to select what to clear and the time range where supported. **Reset site permissions** clears permission decisions for the current site.

## Personalize your browser

- Change the launcher icon in **Settings → App icon**. Choose from 13 app icons in numeric order, with Icon 1 as the default.
- Choose Light, Dark or Follow system. Dark theme can darken web content while preserving media colors, with a per-site opt-out.
- Adjust default page zoom from 50% to 150%, or reset it to 100%.
- Choose Google, DuckDuckGo, Bing, Brave or a custom search URL.
- Under Settings → General, independently enable or disable **Google suggestions (Normal)** (on by default) and **Google suggestions (Incognito)** (off by default). Local suggestions remain available in either mode.
- Under Settings → Privacy, choose **Keep history for** 30 days, 90 days (default), 1 year or Forever. Older browsing history and recent searches are removed automatically. Existing installations ask you to choose a limit before the first cleanup.
- Save sites using **Bookmark page**, organize them into bookmark folders or check **Add to shortcut** while bookmarking. Home shortcuts appear in a four-column grid with site icons or initials. Long-press a shortcut to edit or remove it. History and bookmarks can be viewed from the menu.
- Use **Scan QR** to scan a code; tap the preview to refocus for small codes, then **Copy** the result or **Open** it. **Share url qr** creates a large, offline QR code of the current page, ready for another device to scan.

## Ad and element blocking

- Ad blocking uses EasyList, AdGuard filters 2 and 11, and uBlock Origin filters. Rules compile on demand, and element hiding begins when the page first becomes visible. Open **Filters** or Settings → **Filter lists** to add, remove, enable or disable URLs, including custom lists.
- Automatic filter updates are off by default. Tap **Update** to refresh enabled lists manually or turn on **Auto update on launch**. New lists receive their initial rules automatically.
- The blocked-request counter opens filter management. Use **Block element** to highlight an unwanted page element, adjust the selection, preview and confirm. Use **Blocked elements** to undo saved rules. **Site settings** lets you disable ad blocking on an individual site.

## Download videos and files

1. Play a video on a supported website. A small download icon appears for the most recently played video and stays available while it is paused, including in fullscreen.
2. Tap the icon, wait for the media details to load, and choose a filename, available quality, audio or subtitle track. Select **Download** or **Record** for a supported live stream. The **Media** menu can also list detected sources.
3. Open **Downloads** to see transfer speed, downloaded and total size, progress, pause/resume and bulk controls. The displayed total retains a known media size estimate (marked ≈) until the actual size is available. Tap a transfer for its available actions, including Retry, Refresh link from page, rename, open, share or delete.
4. In Settings, choose a download folder (Downloads by default), 1–16 threads, simultaneous downloads (0 = Unlimited), or a global speed limit.

Remmium supports ordinary files, progressive video, HLS and DASH, and combines supported audio/video streams where possible. Parallel file downloads write directly into a single temporary file with validated range checkpoints, saving temporary storage and supporting resume after restart. Remmium can fall back to a single connection and use an available WebView source for certain HTTP errors. Downloads can continue in the background with a notification. If internet or storage runs out, transfers pause. Free space is checked before starting. DRM-protected streams and YouTube downloading are unsupported.

## Backup and restore

Open **Settings → Export backup**, select Settings, Bookmarks, Shortcuts, Filter list URLs, Blocked elements or History, and save the JSON file. History is unchecked by default. **Restore backup** imports only categories present in the selected file, supports older Remmium backups and respects the active history retention limit. Cookies, private browsing data, device permissions and the device-local incognito lock are excluded.

## About and development

**Settings → About** shows the installed version and includes the Update page.

Build with JDK 21 and Android SDK 37.2 using the Gradle wrapper.

```powershell
.\gradlew.bat -q assembleDebug
.\gradlew.bat -q assembleRelease
```

On macOS/Linux, use `./gradlew`. Release signing uses local signing properties and a private keystore; keep both backed up securely. Built APKs are copied to the git-ignored `dist/` folder.

For contributors, see [SPEC.md](SPEC.md), [AGENTS.md](AGENTS.md), [progress](docs/PROGRESS.md) and [manual testing](docs/TESTING.md). Website and WebView compatibility vary by device.
