#!/usr/bin/env bash
set -u
# Same landscape geometry as the Redmi Note 10 Pro (2400x1080).
adb shell wm size 1080x2400
adb shell wm density 440
status=0
bash tools/run_native_acceptance.sh > build-output/tests.log 2>&1 || status=$?
adb pull /sdcard/Download/CinemaShots build-output/shots || true
tail -n 150 build-output/tests.log
exit "$status"
