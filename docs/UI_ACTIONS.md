# UI restyle action inventory

Pre-edit inventory from 1.1.6. Each entry is reachable from its original screen or menu.

- Browser bar: security notice, address search and suggestions, reload/stop, blocked request count opens Filters, back, forward, home, tab view, menu. Start page search, shortcut open, long-press Edit/Remove and + add; fullscreen download control.
- Menu: Incognito tab, Bookmarks, Bookmark page, History, Add shortcut, Clear data, Block element, Blocked elements, Filters, Site options, Downloads, Media, New tab, Find, Desktop, Share, Share url qr (disabled on home), Copy link, Settings, Scan QR, Exit. `grid()` has only the menu caller.
- Tabs: Normal and Incognito with counts, select each tab, close each tab, New tab/New incognito tab, Close all incognito tabs, Close; legacy separate-window switch retained.
- Settings: Theme, Dark web content (Dark only), App icon, Search engine/custom URL, Media grabber, Request sites in English, Allow links to open other apps, Ad blocking, Block popups and automatic redirects, Download threads, Simultaneous downloads, Global speed limit, Set as default browser, Filter lists, Clear browsing data, Reset site permissions, Download folder, Export backup, Restore backup, About, Cancel, Save. App icon picker: four radio choices, Apply/Cancel. About: GitHub link and Close.
- Download folder: Use Downloads, Choose folder, Cancel (system folder picker). Download file: editable filename, Download/Cancel. Save image: editable filename, Save/Cancel.
- Downloads: running/receiving/stopping Pause or Stop recording and Cancel, queued Cancel, paused Resume, failed/canceled/expired Retry, failed/expired Refresh link from page, paused/failed/canceled/expired Delete, completed Open each result, Share, Rename and Delete; Rename Save/Cancel, Delete confirmation Delete/Cancel, Close.
- Bookmarks: folder selection, New folder (name, Create/Cancel), Close; folder list Add and Back, Remove folder (Remove/Cancel), entry open, long-press Edit/Add to start page/Delete. Bookmark/shortcut editor Title, URL, folder selector for bookmark, Save/Cancel. History: open entry, Clear (opens privacy UI), Close.
- Filter lists: toggle each list, remove each list, Update, Add (URL, Add/Cancel), Done; invalid/duplicate URL notice retained.
- Block element: Widen, Narrow, Preview, Block, Cancel. Blocked elements: tap each rule to undo, Close.
- Site options: Disable ad blocking, Disable dark content, Desktop mode, Save/Cancel. Find: search input, Next, Previous, Close (clear matches).
- Page context menu: Open in new tab, Open in background tab, Open in incognito tab, Copy link, Copy link text, Share, Download link; image Open in new tab/Open image in new tab, Save image, Copy image address, Share/Share image, Cancel. Existing conditional link/image actions and tab mode preserved.
- Media sheet: thumbnail, filename, resolution/codec/size, audio track, subtitles, Download/Record, Cancel; disabled until available. QR scanner: tap preview to refocus; result Cancel/Copy/Open; Share url qr: selectable URL and Close.
- Privacy: history time range, History, Cookies, Cache, Site storage, Form and site permission data, All WebView browsing data when supported, Clear/Cancel. Export backup: six category choices, Export/Cancel (none disabled); restore backup preview Restore/Cancel.
- Site permission: Allow/Block/cancel denial; file chooser and system permissions remain. HTTPS fallback: Open HTTP/Cancel. Other system choosers and notices unchanged.

## Source review after restyle

Checked the original action lists and changed call sites against this inventory. Menu retains the original 21 callbacks (20 paged items plus Exit in the footer), plus Close. Tab mode branching and all tab actions remain. Settings retains preference keys, validation, save/recreate and action callbacks. Downloads retains its state-dependent actions, live refresh loop and source-refresh behavior; labels are now rows with progress. Library, filters and blocked elements keep their original database/site mutations and dialogs, with empty states and full-screen navigation. Context menu retains its original conditional action list; media sheet retains its catalog, disabled/enabled action and dismissal callbacks. Find, QR, backup, privacy, permissions and confirmation actions remain reachable. This is source inspection and compilation only; manual interaction checks are pending.

1.1.8 additions: menu pencil, drag handle/up/down, Save/Cancel ordering; tab count long-press adds a same-mode tab, left/right swipes select adjacent same-mode tabs, tap still opens Tabs. Media menu can explicitly select detected request candidates if playback detection cannot provide a source. All existing menu callbacks remain in the ordered list; Exit and Close remain in the footer.

1.2.0 additions: Incognito toggles the entire session, tab mode changes and closing tabs update in place. Downloads provides mode-specific live rows and inline/bulk controls. Bookmark editor adds Add to shortcut. Menu rows/cols and default zoom are saved settings; address display changes on focus. Media shows loading until validated details, retains Cancel and hides Download on error. Completed private downloads intentionally leave no history entry; files remain saved.

1.2.1 retains both tab sets on app switching and reopens reclaimed pages in their existing tab positions. Reload remains available if a renderer repeatedly crashes. Explicit close, close-all and Exit retain their existing behavior.

1.2.2 adds Settings → Incognito lock (authenticate to enable or disable), a secure lock screen with Unlock, Use screen lock on Android 11+, Normal tabs and Close all incognito tabs, and Filter lists → Auto update on launch, off by default. Manual Update, Add, Remove and Done remain available.

1.2.3 lets the user drag the download icon horizontally on played media, including fullscreen. A tap still opens Download media; a drag only moves the icon.

Settings → About → Update has Auto check for update & notify (Daily, Once a week, Once a month), Check for update and Update now. The 1.2.5 new-version popup has Update (opens the update page) and Ignore today (suppresses automatic alerts until tomorrow). Android installation permission can be granted explicitly after the APK is saved.

1.2.6 replaces all launcher artwork and lists Icon 1 (default) through Icon 13 under Settings → App icon, with Cancel and Apply.

1.2.7 adds long-press Home to edit the address, local suggestions in both search fields, single-line tab titles and URLs, same-mode adjacent tab selection on Close and exhausted Back, and retained download size estimates.

1.2.8 adds live Google suggestions in both search fields and both modes, alongside local suggestions. Selecting a Google suggestion submits it to the configured search engine.

1.2.9 adds Settings → General → Google suggestions (Normal) and Google suggestions (Incognito), with individual switches saved through the existing Save action.

1.3.0 adds Reopen closed tab to the menu and normal tab list, and Settings → Privacy → Keep history for (30 days, 90 days, 1 year, Forever), with a first-cleanup choice for existing installations. Incognito Google suggestions default off.

1.3.2 adds hold Menu to refresh, home shortcut sort (Old to new, New to old, Custom) and Custom drag editing with Done. The Block element bar has a three-line top/bottom handle at the right. QR and other runtime permission denials provide visible retry instructions and an App info button; Settings → App permissions opens Android App info.

1.3.3 adds the four-column startup profile chooser, Add tile, Show at startup checkbox and optional PIN gate. Settings → Profiles manages name, color/photo, PIN, default and removal. The menu header icon/name opens the switcher, while Exit, Settings and Close occupy the fixed footer. Fresh launches reuse an unused empty tab; a switch restores the selected normal tab and closes private tabs.
