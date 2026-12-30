# StickyNotes

[Polski](README.md) | **English**

A Google Keep-style notes app for Android that syncs with your own Nextcloud. Every note is a plain Markdown file, so you can also open it in a browser or in other apps.

On phones set to Polish, the app is in Polish and is called Karteczki. It is the same app and the same APK.

<p>
  <img src="docs/en/list.png" width="24%" alt="Notes shown as colorful cards">
  <img src="docs/en/reminder.png" width="24%" alt="Choosing a reminder time">
  <img src="docs/en/format-bar.png" width="24%" alt="Editor with a checklist and the format bar">
  <img src="docs/en/dark.png" width="24%" alt="Dark theme and note colors">
</p>

## Features

- **Notes and checklists** with colors, background patterns, several labels per note, pinning, an archive and search
- **Convenient checklists**: drag items together with their sub-items, checked items move to the bottom, delete all checked items at once
- **Select several notes** by long-pressing a card, and **sort** by edit date or title
- **Live Markdown formatting**: the markers show only on the line you are typing
- **Format bar** with undo and redo
- **Dictation**: a recording is turned into text on the phone, or into a checklist if you start with “make a list”
- **Photos** from the camera, the gallery and the Android share menu
- **Reminders**: one-time, daily, weekly, monthly and yearly
- **Widgets**: “Notes” (all, pinned or a single label) and “Note”, where you can tick off a checklist on the home screen
- **Import from Joplin** from a JEX file, including photos
- **Works offline**: changes are sent when the network is back
- **Light and dark theme**, following the phone or chosen in Settings
- **English and Polish**, following the phone's language; on Android 13 or newer you can also choose the language for this app in the system settings

<p>
  <img src="docs/en/widget-notes.png" width="38%" alt="Notes widget">
  <img src="docs/en/widget-note.png" width="30%" alt="Note widget with a checklist">
</p>

## On Linux

<img src="docs/linux.png" width="70%" alt="The app in Cinnamon: note list and the tray icon menu">

The same app runs on your computer, with the same notes, labels, reminders and photos. Dictation and widgets are Android only.

- **Tray:** closing the window hides the app to its tray icon. Click the icon to bring it back; its menu has new note, new list, sync and **Quit**.
- **Reminders** show up while the app is running. To start it with your computer, add `/opt/karteczki/bin/Karteczki --tray` to startup applications.
- **Keys:** Ctrl+N makes a new note, Esc goes back to the list. Right-click selects a card.
- **Install (Fedora):** `sudo dnf install ./karteczki-1.9.2-1.x86_64.rpm`
- **Data** is in `~/.local/share/karteczki`, including the app password in a file only you can read.

## On Windows

The same app as on Linux, with a tray icon. It needs 64-bit Windows 10 or 11.

- **Install:** run `karteczki-1.9.2-setup.exe`. It needs no administrator rights, and you can choose to start the app with Windows. The file is not signed, so SmartScreen may warn you: choose **More info**, then **Run anyway**.
- **Reminders** show up as Windows notifications while the app is running.
- **Data** is in `%LOCALAPPDATA%\karteczki`, including the app password, and stays there after you uninstall. To remove it too, log out in the app first, then delete that folder.

## Requirements

- Android 9 or newer
- Nextcloud with the [Notes](https://apps.nextcloud.com/apps/notes) app 4.1 or newer enabled (photos need 4.12.3), reachable over HTTPS

## Getting started

1. Install and enable Notes in Nextcloud.
2. Download the APK from the [latest release](https://github.com/artekw/nc-stickynotes/releases/latest) and install it on your phone.
3. In the app, enter your server address and log in through the browser. StickyNotes gets its own app password, which you can revoke at any time in the Nextcloud settings.

The message “API not found” usually means that the Notes app is not installed or not enabled.

## How notes look in Nextcloud

| In StickyNotes | In Nextcloud |
|---|---|
| title | the file name; when a file name can't hold it exactly (e.g. `?`) or it is the same as the first line, also a `<!-- title:What next? -->` comment at the end of the file |
| first label | subfolder / category |
| further labels | a `<!-- labels:Work\|Urgent -->` comment at the end of the file |
| pin | favorite |
| archive | the `Archiwum/` folder |
| color or background pattern | a `<!-- color:red -->` comment at the end of the file |
| reminder | a `<!-- reminder:2026-11-10T18:00 weekly -->` comment at the end of the file |
| photos | files in `.attachments.<id>/`, `![](…)` in the note |
| checklist | `- [ ]` / `- [x]` |
| delete | Nextcloud trash |

- **Archive:** the folder is called `Archiwum` (Polish for “archive”) in every language, so phones set to different languages share the same archive.
- **Labels:** adding another label does not move the file. If you remove the first label, the file moves to the folder of the next one. Versions 1.7 and older show the comment with further labels as text.
- **Conflicts:** if the same note changes in two places at once, both versions are kept, and “(conflict)” is added to the title of the local one.
- **Locks:** a note opened in the Nextcloud editor in a browser may be locked, sometimes even after the tab is closed. Your change then waits on the phone. If nobody is editing the note in the browser anymore, tap **Unlock** in the message above the list.
- **Photos** are scaled down to 2048 px and lose their EXIF data, including location. Removing a photo from a note does not delete the file in Nextcloud; it is deleted together with the note.

## Dictation

Tap the microphone in a note and speak. The text is added at the end of the note, and the recording is then deleted. If turning it into text fails, the recording is kept and you can try again.

- **Checklist:** start with “make a list” and name the items. “Make a shopping list” also fills in the title if it is empty. Say “comma” or “and” between items to separate them. If the note ends with a checklist, the new items are added to it.
- **Language:** the same as the app's language.
- **Requirements:** Android 12 or newer and a phone supported by [ML Kit](https://developers.google.com/ml-kit/genai/speech-recognition/android). A speech model may be downloaded the first time.
- **Privacy:** the recording and the text are processed on the phone and are not sent to Google. The ML Kit library sends Google [data about its performance and usage](https://developers.google.com/ml-kit/terms).

## Import from Joplin

Export your notes from Joplin to a JEX file, then choose **Settings → Import from Joplin** in StickyNotes.

| In Joplin | In StickyNotes |
|---|---|
| notebook (also nested) | label, e.g. `Home/Kitchen` |
| title | title; a first line that repeats it is removed from the text |
| tags | `#tag` at the end of the note |
| to-do | a checkbox with the to-do's title |
| to-do due date | reminder |
| images | photos (up to 2048 px, JPEG) |
| other attachments | only the name, in the text |

Importing again on the same phone skips notes that are already there. Encrypted and locked notes are skipped.

## Building

You need JDK 21 and the Android SDK (the `ANDROID_HOME` variable), or simply Android Studio.

```sh
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`. It is signed with the local debug key, so use your own key before publishing. An update installs over an older version only if both have the same signature.

The Linux package (also needs `rpmbuild`) ends up in `desktop/build/compose/binaries/main/rpm/`:

```sh
./gradlew :desktop:packageRpm
```

The `desktop` module compiles the same files from `app/src/main/java`. Platform differences live in `Platform.kt` (Android), `Linux.kt` and `Windows.kt`.

The Windows installer is built on Linux: `desktop/windows/build.sh WINDOWS_JDK_DIRECTORY`. What it needs is listed at the top of the script.

## Tests

```sh
./gradlew testDebugUnitTest :desktop:test
```

They run without an emulator, against a fake API. To run the sync scenarios against a real server as well, set `NC_URL`, `NC_USER` and `NC_PASSWORD`.

> **Warning:** use a test account. The tests delete all notes from it.

## License

[MIT](LICENSE). The DM Sans and Playfair Display fonts (OFL) and the Lucide icons (ISC) have their licenses in `app/src/main/assets/licenses`.

---

This app was created with the help of AI.
