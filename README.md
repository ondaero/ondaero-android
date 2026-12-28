# Ondaero for Android

The phone's side of [Ondaero](https://github.com/ondaero/ondaero): it joins your
[Ondaero Hub](https://github.com/ondaero/ondaero-hub) and keeps one WebSocket open to it over TLS. No port is open on
the phone.

## Installing and updating

Android 10 or newer. Download `ondaero-<version>-android.apk` from the
[latest release](https://github.com/ondaero/ondaero-android/releases/latest) and open it on the phone; Android asks once
to allow installs from that app. The `.sha256` beside it is the file's checksum. Ondaero is not on Google Play yet.

Install a newer APK over the old one: the data stays, as long as both come from these releases (Android refuses an APK
signed with another key). The app also looks for new releases by itself. Android does not install an older version over
a newer one: going back means uninstalling first, which removes what is only on the phone.

## Joining your devices

On first start the app opens **Welcome** with three choices:

- **Only on this device**: tasks stay on the phone; a hub can be connected later (Settings → Devices,
  "Connect to a hub").
- **Ondaero account**: sign-in or sign-up by an e-mailed code at Ondaero's own hub, `hub.ondaero.com`, with no server
  of your own.
- **Your own server** (marked "Self-host"): Ondaero Hub on your computer, a Raspberry Pi or a NAS.
  - **Connect to my server**: pick it from the hubs found on this network, enter its address (`host`, `host:port` or
    `https://host`; the port is 47801 unless given) or scan a QR code. Then sign in with a **code from another
    device** (Devices → Add a device: a 12-letter code, its link or its QR code), a **code by e-mail** (when the hub
    can send mail), or a code from an invite (**I was invited**). `ondaero://join` links open the app directly.
  - **Install a new server**: run Ondaero Hub (`docker compose up -d`), then choose the hub (marked "New hub — needs
    setup") and enter the setup code from `docker compose logs hub`, your name, an optional e-mail and the hub's name.

Once joined, tasks made on the phone before are not sent by themselves: the app asks once whether to move them to
the hub or keep them on this device (in an "On this device" list, movable later from Devices → Profile).

The code never travels: the app proves it holds the code with an HMAC bound to the hub's certificate, then pins that
certificate (SHA-256). A device already with the hub asks you to compare a six-digit number before it lets the phone
in (an invite or an e-mailed code is let in at once). See
[the protocol](https://github.com/ondaero/ondaero-hub/blob/main/docs/protocol.md).

## What it does

- the shared focus timer;
- **Tasks**, a planner for one hand, shared through the hub: My day, the next days and a calendar, lists and shared
  spaces, a due date apart from its own reminder (once or repeating), pins, tags, subtasks, files, and assignees and
  comments in a shared space. A change made away from the hub goes when it is back; in a space where you only view,
  nothing can be changed;
- what plays on each device, with play, pause and skip sent to it;
- a remote for each computer: music, volume, Do Not Disturb, screen lock, its apps' sound, sleep and power off, and
  a presentation clicker;
- files and links shared to a computer, and files from computers saved in Downloads;
- the phone's notifications and calls shown on your computers;
- **Devices**: your profile (name and e-mail, sign out), every device of the hub, renaming and removing them,
  adding a new one with a QR code, and inviting a person (code, QR code and link, or by e-mail).

The app follows the phone's language: English, Ukrainian and Russian.

## Reminder cards

Tap the subtask count in a task or its reminder to fold or reopen the list. Checking a step in a reminder
updates that step on connected devices and leaves the parent task open. Snoozing affects this phone only.

In notification settings, choose whether to show task titles and interactive subtasks on the lock screen.
Anyone holding the phone can change visible steps there. The usual screenshot controls can capture the card,
and screen sharing may show it too. Fold the list to leave only its progress visible.

## Building

JDK 17 and the Android SDK (platform 35):

```
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

## License

GPL-3.0-or-later. Ondaero is a fork of [Isle](https://github.com/zickrian/isle) by zickrian. QR scanning uses
[zxing-android-embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache-2.0).
