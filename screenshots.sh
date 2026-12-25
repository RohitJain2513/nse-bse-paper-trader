set -e
mkdir -p shots
adb install app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
for tab in 0 1 2; do
  adb shell am force-stop com.papertrader
  adb shell am start -W -n com.papertrader/.MainActivity --ez demo true --ei tab $tab
  sleep 45
  adb exec-out screencap -p > shots/tab$tab.png
done
if adb logcat -d | grep -A20 "FATAL EXCEPTION" | grep -q com.papertrader; then
  adb logcat -d | grep -A30 "FATAL EXCEPTION"
  exit 1
fi
