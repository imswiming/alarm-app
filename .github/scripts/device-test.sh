#!/usr/bin/env bash
# Runs the on-emulator tests and keeps the screenshots, even when a test fails.
set +e
gradle connectedDebugAndroidTest
status=$?
mkdir -p screenshots
for name in ringing reminder editor reminder-dialog editor-bottom repeating-list one-off-list; do
  adb pull "/sdcard/Download/$name.png" screenshots/
done
exit $status
