#!/usr/bin/env bash
set -u
cinema_test_status=0
# Android data connections are disabled; host Gradle/ADB connectivity is unaffected.
adb shell svc wifi disable
adb shell svc data disable
./gradlew connectedDebugAndroidTest || cinema_test_status=$?
mkdir -p build/acceptance
cinema_control=build/acceptance/control-project-native.mp4
if adb pull /sdcard/Download/CinemaAcceptance/control-project-native.mp4 "$cinema_control"; then
    python3 tools/check_control_project.py "$cinema_control" > build/acceptance/control-check.txt 2>&1 || cinema_test_status=1
    cat build/acceptance/control-check.txt
else
    rm -f "$cinema_control"
    cinema_test_status=1
fi
cinema_sync=build/acceptance/sync-10min-native.mp4
if adb pull /sdcard/Download/CinemaAcceptance/sync-10min-native.mp4 "$cinema_sync"; then
    ffprobe -v error -show_streams -show_format -of json "$cinema_sync" > build/acceptance/sync-metadata.json
    for cinema_position in 1 599; do
        ffmpeg -v error -y -ss "$cinema_position" -i "$cinema_sync" -t 0.5 -vf fps=24 "build/acceptance/sync-$cinema_position-%02d.png" || cinema_test_status=1
    done
else
    rm -f "$cinema_sync"
fi
exit "$cinema_test_status"
