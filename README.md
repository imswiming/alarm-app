# Alarm

A personal Android alarm clock with repeating and one-off alarms, reminders, and one-way
copying of alarms into the phone's Google Calendar.

Every push to `main` is tested on an emulator, then published as a release.

## Install on a phone
1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases/latest) (on most phones, the `app-arm64-v8a-release.apk` file).
2. In Obtainium choose **Add app** and paste `https://github.com/imswiming/alarm-app`.
3. Tap **Install**, and allow Obtainium to install apps when Android asks.
4. Open the app, allow notifications, and tap **Test** with the phone locked.

## Signing key
Updates only install over the old app if signed with the same key. A backup is in `signing/`
(not in git), and the copy used by the build is in the repository's Actions secrets.
