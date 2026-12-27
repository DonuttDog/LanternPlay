[简体中文](../使用教程.md) | English

# User guide

LanternPlay used to be called RemotePlayer. Files, folders and packages keep the old name so that updates keep working.

This guide describes the latest version. It covers the same ground as the Chinese guide, but leaves out the notes on which version introduced what.

- [On the PC](#on-the-pc)
- [On the phone](#on-the-phone)
- [Updating](#updating)
- [Away from home](#away-from-home)
- [Questions and problems](#questions-and-problems)
- [Desktop player](#desktop-player)

## On the PC

### 1. Install

Run `RemotePlayer-Setup-x.y.z.exe`, then open LanternPlay. Its icon appears in the system tray at the bottom right. The installer asks about:

- **FFmpeg**: needed for thumbnails and conversion. Videos play without it, but there are no thumbnails, and formats the phone can't play can't be converted. To add it later, run the installer again and tick it.
- **Starting when you sign in to Windows**: you can change this later in the tray menu.
- **Windows Firewall**: allows private networks only and asks for an administrator. If Windows treats your home Wi-Fi as a public network, phones still can't connect. Open its properties in Windows under Settings → Network & internet and change it to a private network.

Settings, history and thumbnails are stored in `%LOCALAPPDATA%\RemotePlayer\server`, called the “data folder” below. Updating keeps it, and uninstalling keeps it unless you choose to delete it.

**Without installing**: extract `RemotePlayer-PC-x.y.z-windows.zip` to a folder where it can stay, and run `RemotePlayerServer.exe`. In this case the data folder is the folder you extracted to. To add FFmpeg, put `ffmpeg.exe` and `ffprobe.exe` in its `ffmpeg` folder or on the system PATH, then restart the service. When Windows shows a firewall prompt on the first run, allow private networks.

**Switching from the ZIP to the installer**: choose the folder you extracted to as the install location. Your libraries and paired phones stay as they were.

Right-click the tray icon for the PC's address, the pairing code, “Start with Windows”, “Connect before sign-in after a restart”, and “Quit”.

### 2. Add libraries

Choose “Open player” in the tray menu, then add folders in “Settings → Libraries”, or drag folders into the player. A library has no type: videos, songs and pictures can share a folder, and you can use as many subfolders as you like.

- **Lyrics**: put an `.lrc` file with the same name next to the song, such as `Sunny.flac` and `Sunny.lrc`. UTF-8 and GBK both work.
- **Subtitles**: put an `.srt`, `.ass` or `.vtt` file with the same name next to the video.
- **Covers**: a picture with the same name as the song, or `cover.jpg` or `folder.jpg` in the folder, is used as the cover and isn't listed as a picture.

### 3. Share them with your phones

On the same page, choose which phones can see each library and whether it's available away from home. New libraries aren't shared, so phones don't see them until you allow it.

### Good to know

- The status page at `http://127.0.0.1:8686` shows the pairing code too. The tray menu opens the player's settings if the player is installed, and a web page if it isn't.
- To change the port, quit the service, edit `port` in `config.json` in the data folder, and start it again.
- Added and deleted files show up within about 2 seconds.
- **If a library moves** because you changed the drive, or moved or renamed the folder, don't remove and add it again. Go to “Settings → Libraries”, open the library and choose “Change location…”. Sharing, progress, favorites, downloads and privacy settings are kept. If the new folder doesn't match the old one, LanternPlay asks first.

## On the phone

1. Copy `RemotePlayer-x.y.z.apk` to the phone and install it. Android asks you to allow installing unknown apps.
2. Connect the phone to the **same Wi-Fi** as the PC and open the app. Your PC appears in the list. Tap it and enter the **6-digit pairing code** from the tray menu. If it doesn't appear, enter `http://<PC's IP address>:8686` yourself.

### Home and appearance

- **The large picture at the top** is what you were just watching or reading. Tap it to carry on where you stopped. After you finish an episode, it offers the next one, if the file names look like a series. Press and hold it to open its folder or remove it from the list. Folders of ordinary photos don't appear here, only under “Continue”.
- **“Continue”** lists the other videos, comics, books and music you're in the middle of. **“Libraries”** lists the libraries on the PC and on the phone. Press and hold one on the phone to make it private, rename it or remove it. “Add phone folder” adds a folder from the phone. “Favorites” and “Recent” are further down.
- **New items**: when something is added to a library on the PC, the library's card shows its pictures and how many items are new. They are in the top row when you open the library. Episodes, folders and albums added together count as one.
  - Items disappear from the row once you open them, on the phone and the PC alike, or after 14 days. “Mark all as seen” clears the row, and pressing and holding an item removes just that one. The files aren't touched. If you've turned off history, you need to clear them yourself.
  - New episodes of a series you're watching are shown on its card under “Continue” instead.
  - Photos, private libraries and folders on the phone aren't included.
- The buttons at the top right are for searching all libraries, downloads and settings.
- Clearing “Continue” or “Recent” only empties the list. Your progress and bookmarks stay. To delete progress as well, go to Settings → “Privacy and history”.
- Settings → “Appearance”:
  - “Theme”: dark, light or the same as the system.
  - “Reduce motion”: switches pages and songs without animation. It also applies when animations are turned off in the system.
  - “Language”: English, Chinese or the same as the system. On Android 13 and later, you can also change it under App languages in the system settings.

Swipe in from the left or right edge of the screen to go back.

### Folders

- Items are listed in this order: folders, videos, music, books, pictures. If a folder has more than one kind, you can filter at the top.
- In the folder of a series you've started, the main button continues with the next episode. “Start over” plays from the first one.
- “Play in order” and “Shuffle” play what is listed in this folder with the current filter, without subfolders.
- **Shuffling with subfolders**: if the subfolders contain something to play, you'll see two more buttons. If there are several kinds, you choose videos, music or pictures first.
  - “Any series” picks a show, film, album or comic and starts from the beginning. Usually one folder is one series. Numbered folders, such as Season 1 and Season 2 or CD1 and CD2, count as one. If a folder contains several films, each is separate. Extras are left out when the main feature is next to them. What you haven't seen comes first, and nothing repeats within a round.
  - “Shuffle all” mixes all the videos or songs in the subfolders, up to 1000 at a time. For pictures, the button is “Any comic” and opens one at the first page.
  - Only this library is used, and only downloaded items when you're not connected to the PC. Subfolders that are only visible on the PC are left out.
- The buttons at the top right search by file name, add the folder to your favorites, download it, and open “Sort and view”. There you can sort by name, pinyin, date added, date modified or size, switch videos between a list and a grid, and show or hide books. Each library remembers its own choice.
  - Date added is when the file arrived on the PC, so an old file you just copied counts as new.
- Video names are shown without source details such as 1080p or WEB-DL, unless that would make two names the same. Press and hold to see the full file name.
- Pull down to refresh. Press and hold a file to play it next, add it to the end of the queue or add it to your favorites.
- In long folders, a scroll bar appears on the right as you scroll. Drag it to jump anywhere.

### Playback bar

- What's playing is shown at the bottom. Tap it to open the player.
- **Swipe left for the next item, right for the previous one.** This also works on the large cover in the player.
- Going back from the first item plays it from the start. For videos and long recordings, you can undo this for a few seconds.
- When you leave a video, it goes on as sound only if “Keep playing video sound in the background” is on, and pauses if it's off. If a video comes up in a mixed queue while the phone is locked, the same setting decides whether you hear its sound or it is skipped.

### Video gestures

| Gesture | What it does |
|---|---|
| Tap | Show or hide the controls |
| Double-tap the middle | Pause or play |
| Double-tap the left or right side | Skip back or forward. Keep tapping to skip further. When zoomed in, double-tapping anywhere zooms out |
| Slide left or right | Seek. You can undo it for a few seconds. Swiping in from the edge goes back instead |
| Slide up or down on the left half | Brightness |
| Slide up or down on the right half | Volume |
| **Press and hold** | 2× speed until you let go |
| Hold, then slide left or right | Change speed: 1.5× ← 2× → 2.5× → 3× → 5× → 10× |
| Hold, then slide **up** | “Release to keep this speed” appears. Let go to keep the speed |
| Hold again while a speed is kept | Starts from 2× again. Let go without sliding up to return to 1× |

You can also tap the speed label at the top to return to 1×. To change how far the buttons and double-tap skip, go to Settings → “Video playback” → “Skip length (buttons and double-tap)”. The shortest is 2 seconds.

Speed, subtitles and audio track, picture, rotation and the queue are below the progress bar. The sleep timer, playback order and background sound are under “More” at the top right.

**Rotation**: follows the phone by default. Tap “Landscape” or “Portrait” to switch and stay there. Press and hold the button for “Follow the phone” or “Match the video”.

**Continuing**: a video you've started continues from where you left off, and you can choose to start over. In the settings, you can switch to “Ask every time” or “Always start from the beginning”. Videos watched for less than 5 seconds aren't remembered. A video counts as watched when only the credits are left: more than 90% seen, with less than 15 seconds or 3% to go.

**Picture-in-picture**: the button next to the title shrinks the video to a small window on top of other apps. Turn on “Picture-in-picture when going to the home screen” to make this automatic. Closing the small window pauses the video. It's off for private libraries until you turn on “Picture-in-picture” under Settings → “Privacy and history” → “Allowed in private libraries”.

**Several languages in one file**: open “Audio and subtitles” to choose. The desktop player starts with the ones in the interface language if the video has them.

**Formats the phone can't play**, such as some WMV and RMVB files, are converted by the PC while you watch. “PC is converting” appears below the title, and seeking works as usual.

### Pictures and comics

- Swipe to change pictures. Pinch or double-tap to zoom. When zoomed in, drag to the edge of the picture and keep going to turn to the next one.
- To zoom with one hand, double-tap without lifting your finger the second time, then drag down to zoom in or up to zoom out.
- Tap the left or right third of the screen to turn pages, and the middle to show or hide the buttons. You can turn off “Tap the sides to turn pages” under “Reading mode”.
- “Reading mode” offers “Sideways”, “Right to left” for manga, and “Scroll down” for long strips. Each folder remembers its own mode, and other chapters in the same parent folder follow it.
- Your place is remembered for each folder, and the folder shows a button to continue. If you open the wrong picture by mistake, you can go straight back to where you were.
- At the bottom, you can drag to any picture, rotate it (the file isn't changed) or start a slideshow with 4 seconds per picture.
- “Turn pages with the volume keys” is also under “Reading mode”. While it's on, the volume keys only change the volume when buttons or menus are showing.
- The screen stays on for 5 minutes after your last touch.
- HEIC, AVIF and TIFF files on the PC are converted before they're shown. For pictures stored on the phone, it depends on what the phone supports.

### Books

- LanternPlay opens TXT, EPUB and DOCX. Books are listed together with videos and pictures. Readme files and texts under 3 KB are tucked away at the bottom of the folder. To hide books in a library, turn off “Show books” under “Sort and view”. You can also open a book from another app with LanternPlay; this leaves no history.
- Swipe or tap the sides to turn pages. Tap the middle for the menu. The volume keys turn pages too. Slide up or down along the left edge to change the brightness, and tap “Auto” to follow the system again.
- **Layout**: font size, line and paragraph spacing, margins, indentation, alignment and font. You can import your own font files. Under “Page turning”, the animation can be “Curl”, “Slide”, “Cover” or “None”. There are several paper colors, and you can set your own background and text colors for day and night. These settings apply to all books.
- **What is kept from the file**: pictures and the book's own table of contents. In DOCX files, headings become chapters. The book's own fonts, colors and table lines are not used. Old DOC files, EPUBs with copy protection and DOCX files with a password can't be opened. Save a DOC as DOCX in Word first.
- **“Join broken lines”**: some TXT files break every sentence over several lines. LanternPlay recognizes and repairs this. If it guesses wrong, switch it under “More”.
- **Encoding** (TXT only): detected automatically. If the text is garbled, choose another one under “More” → “Encoding”. Each choice shows a preview.
- **Chapters**: a book's own table of contents is used if there is one. Otherwise a chapter rule is chosen automatically. You can pick another rule or write your own as a regular expression, with a preview of what it finds. To fix a single chapter, press and hold it in the table of contents, or press and hold a line in the text to make it a chapter.
- **Text replacement**: fixes typos, unifies names or removes ads, for this book or for all books. It supports regular expressions, import and export. Only the display changes, never the file. Expressions that are too slow are turned off with a message.
- **“Read aloud”**: starts from the current page. To start elsewhere, press and hold a paragraph and choose “Read aloud from here”. The current sentence is highlighted and the pages turn along. If you turn pages yourself, “Back to where it's reading aloud” takes you back.
  - You can skip by paragraph, change the speed from 0.5× to 3×, choose a voice, and set a timer.
  - It carries on when you leave the book, switch apps or lock the phone. Control it from the notification, the lock screen or your headphones.
  - It uses the phone's own speech engine. If you choose a voice marked “online”, the text is sent to the company that provides the voice.
  - It works for private books too. The notification only says “Private content”, and reading carries on after the library locks, until you pause it.
- After you jump to another chapter, “Back to where you were reading” appears at the bottom for a few pages.
- Bookmarks and search are in the menu. Your place is saved automatically.
- The last 30 books you opened from the PC can be read without a connection. Download a book to keep it for good. A single book can be up to 64 MB.

### Music

- The button at the bottom left switches between playing in order, repeat all, repeat one and shuffle. Shuffle plays every song once before any repeats.
- Lyrics scroll along. Tap a line to jump to it, or tap the empty area to switch to the cover.
- **Drag down to close** the player. While the lyrics can still scroll back, drag next to the title or the buttons instead.
- **Recordings of 15 minutes or more**, such as audiobooks and podcasts, continue from where you stopped, with an option to start over. Shorter songs always start from the beginning. The phone and the PC remember this separately.
- “Adjust lyrics” at the top right moves the lyrics earlier or later, separately for each song, and changes their size.
- “Timer” stops playback after a set time or at the end of the current item.
- “Queue” lets you reorder, remove or clear items. You can undo a removal for a few seconds.
- Music plays in the background, with controls in the notification, on the lock screen and on Bluetooth headphones. The queue and your place are restored next time.

### Downloading to the phone

For flights, bad connections, or when the PC is off.

- **Download**: press and hold a file and choose to download it, or use the download button at the top right of a folder. You can include subfolders. You'll see the number of files, their size and the free space first. Subtitles, lyrics, thumbnails and covers come along.
- **Following a series**: press and hold a folder, choose to download it, and tick “Follow: only keep the next few episodes”. LanternPlay then keeps the next 1, 2, 3 or 5 episodes ready. After you watch one, it's deleted and the next one is downloaded. New episodes on the PC are picked up as well. Only automatic downloads are deleted, never those you started yourself. This always waits for Wi-Fi. To stop, press and hold the folder and choose “Stop following”.
- **Wi-Fi only** is the default. You can change it under Settings → “Downloads”.
- **Interrupted downloads** continue where they stopped once the connection is back. On Android 14 and later, this works even if the app has been closed. On earlier versions, open the app.
- **Not enough space**: downloads stop when less than 200 MB would be left. Free some space and continue.
- **Without the PC**: tap “See downloads” on Home, or open a library as usual. Only downloaded items are shown, and search works. Progress is saved on the phone and sent to the PC the next time you connect.
- **Managing downloads**: use the button at the top right of Home. You can pause, continue and delete, and you'll see when a file on the PC has changed.
- **Private libraries**: their downloads are hidden while locked. Files are stored where other apps can't see them, and are deleted when you uninstall the app.

## Updating

**Update the PC first.** The PC doesn't check for updates itself. Look at [Releases](https://github.com/DonuttDog/LanternPlay/releases/latest) from time to time, then run the new installer. It closes LanternPlay, keeps your settings and history, and brings the new phone app along. If you use the ZIP, quit the service from the tray, close the player, extract the new files over the old ones and start `RemotePlayerServer.exe` again.

**The phone updates from the PC**, at home or away. Until the PC is updated, the phone says it's up to date. If it has never been paired or can't reach the PC, it looks on GitHub instead.

- The app checks when you open it and offers the update. You can also use Settings → “About” → “Check for updates”.
- On Android 12 and later, there is usually no installation screen. After the download, LanternPlay closes for a few seconds and is replaced by the new version. If you've allowed it to show on top of other apps, it opens again by itself. Otherwise, tap the notification.
- An update doesn't interrupt playback, reading aloud or downloads. It waits until you've stopped and left the app for a few minutes. Tap “Update now” if you don't want to wait.
- If the phone doesn't allow this, the usual installation screen appears.
- The first time, Android asks you to allow LanternPlay to install unknown apps. Turn it on and go back; the update carries on.
- From a recent version, only the changes are downloaded, usually a few MB.

Pairing, progress, favorites and the queue are kept.

## Away from home

Sign in to the same free Tailscale account on the PC and the phone, and you can reach your PC from any network, including mobile data. Tailscale is built into LanternPlay. You don't need the Tailscale app, it doesn't use the phone's VPN, and you don't need to set up your router or allow access from the internet.

1. **PC**: in the player, go to “Settings → Away from home” and turn on “Built-in network”. The browser opens the Tailscale sign-in page.
2. **Phone**: go to Settings → “Remote access” → “Built-in network”, turn it on and sign in with the **same account**. Your PC then appears there.
3. **Pair once at home.** After that, the app connects through the built-in network when you're out and goes back to the local network when you're home.

- “How does it work?” on both sides has step-by-step instructions, common questions and a list of your devices.
- Only devices you signed in are on the network. The phone must also be paired, and it checks the PC's certificate.
- Tailscale asks you to sign in again every 180 days. A reminder appears before that. You can turn off key expiry for a device on the Tailscale website.
- After 3 minutes on your home network, the phone's side goes to sleep to save power and wakes up when you leave.
- Turning the switch off keeps you signed in. “Sign out” removes the device from the network.

### Keeping the PC reachable

- **Don't put it to sleep or hibernate it.** A sleeping PC can't be woken from outside. Locking it or turning off the screen is fine.
- **It won't fall asleep while you're using it.** While a phone is watching, listening or downloading, and for 30 minutes afterwards, the PC doesn't go to sleep from being idle. Choosing sleep yourself or closing the lid still works.
- **After a restart**, for example after an update or a power cut, the PC waits at the sign-in screen. Tick “Connect before sign-in after a restart” in the tray menu and confirm the Windows prompt. LanternPlay then runs in the background before anyone signs in. You need to be at the PC to set this up once.
  - When you sign in, the one in the tray takes over, and phones are interrupted for a few seconds.
  - Libraries on network drives that need a password only open after you sign in.
  - If the PC asks for a BitLocker password when it starts, nothing can connect until you've entered it.
  - If you move the LanternPlay folder, tick the option again.

## Questions and problems

### Connecting

- **The phone or PC says an update is needed**: use the same version on both, or at least 0.8.0.
- **The PC isn't found**: check that both are on the same Wi-Fi, that LanternPlay is running on the PC, and that the firewall allows RemotePlayerServer. Or enter the address yourself.
- **Wrong pairing code**: after 5 wrong tries, pairing is blocked for 1 minute.
- **The status page doesn't show the pairing code**: open it with the PC's IP address or `http://127.0.0.1:8686`. It's hidden when the page is opened through an unknown domain name, so that malicious websites can't read it.
- **Pairing another phone**: the code stays the same. To make all phones pair again, choose “Remove all phones and change pairing code…” in the tray menu.
- **“The PC at this local address isn't the one you paired with”**: at home, this means the PC's certificate has changed. Pair again. On other networks it's normal: another device has that address. The app doesn't send it your credentials and connects another way.

### Playback away from home

- **Videos stutter**: “Video quality away from home” under Settings → “Remote access” is automatic by default. It starts with the original and drops to 720p, then 480p, if needed. You can choose “Always original” or “Always 720p to save data” instead. At home, you always get the original.
- **Comics and pictures**: large pictures are made smaller on the PC first, so they load faster. When you zoom in, the original is loaded. To turn this off, use “Show smaller pictures first away from home” in the same place.
- **The connection drops**, in a tunnel for example: what's already loaded keeps playing, and playback carries on by itself when the connection is back within 10 minutes.
- **“Playback cache away from home”**: what you've already watched is stored on the phone, so going back doesn't download it again. The default limit is 1 GB. Private libraries and converted video aren't stored.

### Storage and files

- **Cache on the phone**: up to 200 MB of thumbnails and covers, and up to 500 MB of pictures. The oldest are deleted first. “Clear cache” in the settings deletes it all without touching your history or favorites.
- **Lyrics can't be edited because the encoding isn't clear**: changing one line could damage the others. Open the file in Notepad, save it as UTF-8 and try again.
- **Settings file**: `config.json` in the data folder has a backup, `config.json.bak`, which is used automatically if the file is damaged. Progress synced from phones is in `progress.json`, also with a backup. To reset the service completely, quit it and delete these files and their backups.

### Private libraries on the phone

- Tap “Private libraries” on Home, or press and hold the title at the top of Home, and enter your PIN or use your fingerprint. This opens a separate page with “Continue”, “Recent” and “Bookshelf”, your private libraries, favorites and downloads. None of it ever appears on the normal Home page. When it locks, the page closes.
  - **Bookshelf**: comics and books you've opened are added automatically. For others, press and hold them in the folder and choose “Add to bookshelf”.
  - **Clearing**: the broom at the top right clears “Continue”, “Recent” or all private history. Clearing the lists on the normal Home page doesn't affect private libraries. “Clear everything” in the settings does.
  - **Private libraries removed on the PC**: when you open this page, or the privacy settings while unlocked, their private setting, history, favorites and bookmarks on the phone are cleaned up automatically. This needs a connection to the PC and up-to-date versions on both. If the app can't tell whether a library was removed or just isn't shared with this phone, or if the phone still has downloads from it, nothing is deleted. You'll see that a private library “can't be found”; tap it to choose what to clean up. If you clean one up by mistake, it will be a normal library when it comes back.
  - This history is only stored on the phone. It isn't encrypted or synced. You can turn it off under “Allowed in private libraries”.
- **Screenshots** are blocked while private content is on the screen. You can allow them under “Allowed in private libraries”.
- **“Hide private libraries”**: Home no longer shows the card, and the settings don't mention private libraries while they're locked. To open them, press and hold the title at the top of Home. This keeps others from noticing; the protection is still the PIN.
- **Forgot the PIN**: if you've turned on “Unlock with fingerprint”, choose “Change PIN” in the privacy settings and confirm with your fingerprint. If you haven't, and “Unlock with fingerprint” is still shown in the settings, turn it on first; it doesn't ask for the PIN. Only if you've hidden the private libraries and never turned on fingerprint unlock, the only way is to clear the app's data in the system settings, which also deletes downloads and history.
- **“Picture cache for private libraries”** is deleted when they lock. You can keep it for 7 days or for good instead.

## Desktop player

- Start it with “Open player” in the tray menu. If the service isn't running, the player starts it.
- **Opening files**: drag videos, music, pictures, books or subtitles into the window, or click “Open file” on Home. To use “Open with” in File Explorer, turn it on under “Settings → Window and system”. Dragging in a folder adds it as a library.
- **Home** works as on the phone. `Ctrl+F` searches all libraries. Right-click a library for “Make private”, “Open in File Explorer” and “Library settings”.
- **Keyboard**: `F1` lists all shortcuts, `F` is full screen for video. Press `T` while something is playing for a small window that stays on top, and `Esc` to go back.
- **Queue**: move the mouse over a song for “Play next” and “Add to queue”. The queue is on the right of the player page, where you can reorder and remove items.
- **Music page**: cover and controls on the left, lyrics in the middle. Click a line to jump to it, right-click it to edit it.
- **“Desktop lyrics”** float on top of other windows. While locked, the mouse passes through them. `Ctrl+Alt+L` shows or hides them, `Ctrl+Alt+K` unlocks them so you can move them. They hide when another program is full screen. Change shortcuts, size and colors under “Settings → Playback and lyrics”.
- **Pictures**: the mouse wheel or `↑` `↓` zooms, `←` `→` changes pictures, double-click zooms in or out, `R` rotates, space starts a slideshow, `F` is full screen. In comic folders, the wheel turns pages and `Ctrl` with the wheel zooms.
- **Books**: turn pages with the wheel, the arrow keys, space or by clicking the sides. Two pages are shown side by side if the window is wide enough. `[` and `]` change chapters and `N` switches to night colors. Contents, bookmarks and search are at the top right. Right-click a paragraph to copy it, replace text or make it a chapter. Your place on the PC and on the phone is remembered separately.
- **Sleep timer**: the moon in the playback bar stops playback after 15 to 90 minutes or at the end of the current item.
- **Settings**: at the top right of Home, with a search box at the top left. “Appearance” has the theme, “Reduce motion” and “Language”. The language also applies to the tray menu and the web pages.

### Private libraries on the PC

- Go to “Settings → Privacy”, or right-click a library and choose “Make private”. The first time, you set a PIN.
- The library is then only on the private page, which has “Continue”, “Recent” and “Bookshelf” as on the phone. Its progress isn't sent to phones.
- “Remember progress” is on by default. The list of recently played items, desktop lyrics, song names in the tray, and screen capture are off until you allow them.
- While private content is on the screen, the window doesn't appear in screenshots, recordings or shared screens (Windows 10 version 2004 and later). This prevents accidents. It isn't encryption.
- **“Hide private libraries”**: Home and the settings no longer mention them while they're locked. To open them, press and hold “LanternPlay” at the top left of Home. The web admin page, opened in a browser on the PC, still lists all libraries.
- **“Boss key”**: a shortcut that pauses, locks private libraries and hides the player, from any program.
- Lock them at any time from Home or the tray menu. You can also choose how soon they lock by themselves. Locking Windows counts as leaving.
- History can be cleared at the bottom of the same page. This only affects this PC. Progress synced with phones stays in the service.
- Making a library private and sharing it are separate. Phones you share it with can still see it. Make it private on the phone as well if you want that.
- Private libraries are only hidden inside the player. The files aren't encrypted and can still be found in File Explorer.
- **Forgot the PIN**: quit the player, delete `%APPDATA%\RemotePlayer\privacy.json` and set it up again. All libraries become normal ones first.
