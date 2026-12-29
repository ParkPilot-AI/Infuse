#!/usr/bin/env bash
# Runs the instrumented test, then collects its screenshots even when it failed.
status=0
./gradlew connectedReleaseAndroidTest || status=$?
mkdir -p screenshots
for name in 1-form 2-folder 3-playing 4-after-seeks; do
  adb pull "/sdcard/Download/$name.png" screenshots/ || true
done
if [ "$status" -ne 0 ]; then
  adb logcat -d | grep -iE 'codec|ExoPlayer|OMX|TestRunner' | tail -150
  find app/build/outputs/androidTest-results -name '*.xml' -exec cat {} +
fi
exit "$status"
