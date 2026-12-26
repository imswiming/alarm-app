#!/usr/bin/env bash
# Runs the on-emulator tests and keeps the screenshots, even when a test fails.
set +e
gradle connectedDebugAndroidTest
status=$?
# Print which test failed and why.
[ $status -ne 0 ] && grep -rhA15 "<failure" app/build/outputs/androidTest-results
mkdir -p screenshots
for name in ringing ringing-in-use ringing-stacked reminder editor reminder-dialog editor-bottom repeating-list one-off-list; do
  adb pull "/sdcard/Download/$name.png" screenshots/
done
exit $status
