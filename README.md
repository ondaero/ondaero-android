# Ondaero for Android

The phone's side of [Ondaero](https://github.com/ondaero/ondaero): it joins your
[Ondaero Hub](https://github.com/ondaero/ondaero-hub) and keeps one WebSocket open to it over TLS. No port is open on
the phone.

## Joining your devices

On first start the app offers three ways to reach your hub:

- **Scan the QR code** another device shows (Windows or GNOME: Settings → Devices → Add a device);
- **Find it on Wi-Fi** and type the 12-letter invite code;
- **Hub address**, under Advanced, if the hub is not on the same network.

The code never travels: the app proves it holds the code with an HMAC bound to the hub's certificate, then pins that
certificate (SHA-256). A device already with the hub asks you to compare a six-digit number before it lets the phone
in. See [the protocol](https://github.com/ondaero/ondaero-hub/blob/main/docs/protocol.md).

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
- **Devices**: every device of the hub, renaming and removing them, and adding a new one with a QR code.

The app follows the phone's language: English, Ukrainian and Russian.

## Building

JDK 17 and the Android SDK (platform 35):

```
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

## License

GPL-3.0-or-later. Ondaero is a fork of [Isle](https://github.com/zickrian/isle) by zickrian. QR scanning uses
[zxing-android-embedded](https://github.com/journeyapps/zxing-android-embedded) (Apache-2.0).
