#!/usr/bin/env bash
# Boots a Google APIs x86-64 image, whose built-in translation runs arm64 apps, and drives the test APK.
set -uo pipefail
SDK=${ANDROID_HOME:-/usr/local/lib/android/sdk}; export PATH=$SDK/platform-tools:$SDK/emulator:$PATH
IMAGE="system-images;android-34;google_apis;x86_64"
mkdir -p out
[ -n "${GITHUB_ACTIONS:-}" ] && sudo rm -rf /usr/share/dotnet /opt/ghc /usr/local/.ghcup
export ANDROID_AVD_HOME=$HOME/avd; mkdir -p "$ANDROID_AVD_HOME"
yes 2>/dev/null | "$SDK/cmdline-tools/latest/bin/sdkmanager" "emulator" "$IMAGE" > out/sdk.log 2>&1
echo no | "$SDK/cmdline-tools/latest/bin/avdmanager" create avd -n t -k "$IMAGE" -d pixel_6 -c 512M >> out/sdk.log 2>&1 || { tail -20 out/sdk.log; exit 1; }
printf 'hw.ramSize=4096\ndisk.dataPartition.size=2G\nhw.keyboard=yes\n' >> "$ANDROID_AVD_HOME"/t.avd/config.ini
nproc; free -m | sed -n 2p; emulator -accel-check
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics -gpu swiftshader -memory 4096 -cores "$(nproc)" > out/emulator.log 2>&1 &
EMU=$!
fail() { echo "$1"; for f in out/sdk.log out/emulator.log; do echo "-- $f"; tail -n 30 "$f"; done; adb devices; exit 1; }
ADB=$(command -v adb); adb() { timeout "${T:-40}" "$ADB" "$@"; } # nothing may hang the job
adb start-server
for i in $(seq 1 100); do
    kill -0 $EMU 2>/dev/null || fail "the emulator ended"
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    [ "$i" = 100 ] && fail "no boot"
    sleep 6
done
echo "booted after $((i * 6)) s"
adb shell getprop ro.product.cpu.abilist
P=com.catonix.tekken7
T=180 adb install --abi arm64-v8a apk/*.apk || exit 1
adb shell appops set $P MANAGE_EXTERNAL_STORAGE allow
# adb can't always write to shared storage itself, so the files take a stop inside the phone.
put() { # folder: puts testcard in it and compares every file
    local i
    for i in 1 2 3; do
        adb push testcard /data/local/tmp/ | tail -1
        adb shell "mkdir -p '$1' && cp -r /data/local/tmp/testcard '$1/' && cd /data/local/tmp && find testcard -type f | while read f; do cmp \$f '$1'/\$f || echo differs; done; ls '$1/testcard'" > out/put.txt 2>&1
        grep -q eboot.bin out/put.txt && ! grep -qE "differs|rror|denied|No such|not permitted" out/put.txt && { echo "test program is in $1"; return 0; }
        cat out/put.txt; sleep 5
    done
    echo "CHECK FAIL the test program did not get into $1"
}
put /sdcard/Games
adb shell settings put secure immersive_mode_confirmations confirmed; sleep 25 # a fresh boot is busy for a while
adb logcat -c
("$ADB" logcat > out/logcat.txt 2>&1 &)
(while sleep 5; do date +%T; T=4 adb shell "cat /proc/meminfo | head -3; ps -A -o PID,RSS,PCPU,NAME | grep catonix"; free -m | sed -n 2p; T=6 adb pull /data/data/$P/files/run out/ > /dev/null 2>&1; T=6 adb pull /data/data/$P/files/core/shadPS4/log out/ > /dev/null 2>&1; done > out/watch.txt 2>&1 &)
shot() { adb exec-out screencap -p > "out/$1.png"; }
adb shell am start -W -n $P/.MainActivity; sleep 6; shot 1-launcher
adb root > /dev/null; sleep 3; adb wait-for-device
("$ADB" logcat >> out/logcat.txt 2>&1 &) # restarting adb as root ended the first one
# The folder picker belongs to Android; set its result directly.
adb shell "mkdir -p /data/data/$P/shared_prefs; echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"folder\">/storage/emulated/0/Games/testcard</string><boolean name=\"light_stage\" value=\"true\"/></map>' > /data/data/$P/shared_prefs/launcher.xml; chown -R \$(stat -c %u:%g /data/data/$P) /data/data/$P/shared_prefs; restorecon -R /data/data/$P/shared_prefs; D=/data/data/$P/files/core/shadPS4; mkdir -p \$D; echo 40 > \$D/auto_shot_every; chown -R \$(stat -c %u:%g /data/data/$P) /data/data/$P/files; restorecon -R /data/data/$P/files; am force-stop $P"
adb shell am start -W -n $P/.MainActivity; sleep 5; shot 2-folder
adb shell uiautomator dump /sdcard/ui.xml > /dev/null; adb pull /sdcard/ui.xml out/ > /dev/null
tap() { # text
    local b; b=$(python3 - "$1" <<'PY'
import re,sys
s=open('out/ui.xml',encoding='utf-8').read()
m=re.search(r'text="'+re.escape(sys.argv[1])+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print("")
PY
); [ -n "$b" ] && adb shell input tap $b || echo "no button $1"; }
dump() { rm -f out/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb pull /sdcard/ui.xml out/ > /dev/null 2>&1; touch out/ui.xml; }
# Presses Play until the game's process is there. The busy emulator may put its own "System UI isn't
# responding" box on top: choose Wait and go on.
play() {
    local i
    for i in 1 2 3 4 5 6 7 8; do
        dump
        if grep -q 'text="Wait"' out/ui.xml; then tap Wait
        elif grep -q 'text="Play"' out/ui.xml; then tap Play
        else adb shell input keyevent BACK
        fi
        sleep 5; adb shell "ps -A | grep -q $P:game" && return 0
    done
    echo "the game's process never came"; return 1
}
play; for i in 1 2 3; do sleep 2; shot "3-loading-$i"; done
for i in 1 2 3 4 5 6; do sleep 10; kill -0 $EMU 2>/dev/null || break; shot "3-game-$i"; done
adb shell "cat /data/data/$P/files/run/status.txt" | tee out/status.txt
adb pull /data/data/$P/files/run out/ > /dev/null; adb pull /data/data/$P/files/core/shadPS4/log out/ > /dev/null
gone() { grep -a "surfaceDestroyed()" out/logcat.txt | wc -l; }; G0=$(gone)
for i in 1 2 3; do adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 9; [ "$(gone)" -gt "$G0" ] && break; done; shot 4-away
echo "game surface went away: $G0 to $(gone)"
G=$(adb shell "ps -A | grep $P:game | awk '{print \$2}'"); echo "game process while away: $G"
adb shell am start --activity-reorder-to-front -n $P/.GameActivity > /dev/null 2>&1 || adb shell input keyevent APP_SWITCH; sleep 15; shot 5-back-in-game
# Coming back failed now and then, so go away and return a few more times.
for i in 1 2 3; do
    kill -0 $EMU 2>/dev/null || { echo "CHECK FAIL the emulator went down when the game came back"; break; }
    adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 5
    adb shell am start --activity-reorder-to-front -n $P/.GameActivity > /dev/null 2>&1; sleep 6
done
echo "game process after coming back: $(adb shell "ps -A | grep $P:game | awk '{print \$2}'")"
adb shell input keyevent BACK; sleep 3; shot 6-close-question
adb shell "cat /data/data/$P/files/run/status.txt" | tee out/status.txt
adb pull /data/data/$P/files/run out/ > /dev/null; adb pull /data/data/$P/files/core/shadPS4/log out/ > /dev/null
adb pull /data/data/$P/files/core/shadPS4/screenshots out/ > /dev/null 2>&1; adb pull /data/anr out/ > /dev/null 2>&1; adb pull /data/tombstones out/ > /dev/null 2>&1
for t in out/tombstones/tombstone_0?; do head -c 60000 "$t" > "$t.txt"; done 2>/dev/null
grep -h CATONIX_PERF -r out/log | tail -5
grep -hE "CATONIX_SPEED|CATONIX_WORK|surface changed" -r out/log | tail -9 | cut -c1-900
echo "test program: $(grep -ahoE "say_[a-z]_[0-9]+" -r out/log | sort -u | tr '\n' ' ') (t = ms for its threads, n = threads that ran, g = GPU lists before the screen opened, f and a = 9 when fibers and the sound set-up work)"
said() { if grep -aq "say_$1" -r out/log; then echo "CHECK PASS $2"; else echo "CHECK FAIL $2"; FAILED=1; fi; }
said f_000009 "fibers"
said a_000009 "sound set-up"
said c_000009 "settings file"
if grep -q "stage=SETTINGS_READ" out/status.txt; then echo "CHECK PASS settings are noted"; else echo "CHECK FAIL settings are noted"; FAILED=1; fi
grep -ahE "CATONIX_SETTINGS|CATONIX_GPU_TIME" -r out/log | tail -4 | cut -c1-300
# The report comes after 25 s without a picture. A fast machine is through before that.
at() { grep -a "CATONIX : stage=$1" out/logcat.txt | head -1 | awk '{print $2}' | awk -F: '{print int($1 * 3600 + $2 * 60 + $3)}'; }
WAITED=$(( $(at FIRST_FRAME) + 0 - $(at STARTING) ))
if grep -aq "CATONIX_STUCK no new game picture" -r out/log; then echo "CHECK PASS stuck report"
elif [ "$WAITED" -lt 28 ]; then echo "CHECK SKIP stuck report: the first picture came after $WAITED s"
else echo "CHECK FAIL stuck report after $WAITED s"; FAILED=1; fi
grep -ah "CATONIX_STUCK" -r out/log | head -12 | cut -c1-260
grep -ah "CATONIX_REPEATED_FAULT" -r out/run | head -4
grep -ah "CATONIX_GUEST_START" -r out/run | head -5
if [ -n "${SHORT:-}" ]; then echo "SHORT CHECK: the drives and the crash report were not tried"; exit ${FAILED:-0}; fi
source tests/smoke/drives.sh

echo "== touch buttons"
adb shell am start -W -n $P/.PadEditActivity > /dev/null; sleep 3; dump; shot 14-pad-editor
if grep -q 'text="Save"' out/ui.xml && grep -q 'text="Bigger"' out/ui.xml; then echo "CHECK PASS button editor"; else echo "CHECK FAIL button editor"; FAILED=1; fi
tap Bigger; sleep 1; tap Save; sleep 2
fresh; tap_like "Graphics"; shot 14-graphics; adb shell input keyevent BACK; sleep 1; tap_like "Controls"; dump; shot 14-controls
if grep -q 'text="Classic"' out/ui.xml && grep -q 'text="Fighter"' out/ui.xml; then echo "CHECK PASS launcher pages"; else echo "CHECK FAIL launcher pages"; FAILED=1; fi
tap Classic; sleep 1
if adb shell "cat $D/shared_prefs/launcher.xml" | grep -q 'pad_kind" value="0"'; then echo "CHECK PASS touch layout is kept"; else echo "CHECK FAIL touch layout is kept"; FAILED=1; fi
if adb shell "cat $D/shared_prefs/launcher.xml" | grep -q "pad_layout_fighter.*cross="; then echo "CHECK PASS buttons are kept"; else echo "CHECK FAIL buttons are kept"; FAILED=1; fi

echo "== converter"
fresh; tap_like "Support"; shot 15-support; tap_like "Convert PS4 code.*"; sleep 15; dump; shot 15-converter
adb shell "cat $D/files/native/report.txt" | tr -d '\r' | tee out/native.txt | head -20
if grep -q "^functions .* whole" out/native.txt && grep -q 'text="Close"' out/ui.xml; then echo "CHECK PASS converter"; else echo "CHECK FAIL converter"; FAILED=1; fi
adb shell input keyevent BACK; sleep 2; tap_like "Convert PS4 code.*"; sleep 4; dump
if grep -q "Already converted" out/ui.xml; then echo "CHECK PASS nothing is converted twice"; else echo "CHECK FAIL nothing is converted twice"; FAILED=1; fi
adb shell input keyevent BACK; sleep 2

echo "== crash report, with the converted code"
fresh; tap_like "Support"; tap_like "Play with the converted code.*"; adb shell input keyevent BACK; sleep 2
play; for i in $(seq 1 24); do sleep 5; adb shell cat $D/files/run/status.txt | grep -q FIRST_FRAME && break; done; echo "  first picture after about $((i * 5)) s"; sleep 6
adb pull $D/files/run out/run-converted > /dev/null; adb pull $D/files/core/shadPS4/log out/log-converted > /dev/null
grep -ah "CATONIX_CONVERTED" -r out/run-converted out/log-converted | sort -u | head -5 | cut -c1-300
if grep -q "stage=FIRST_FRAME" out/run-converted/status.txt && grep -aqE "CATONIX_CONVERTED (this processor lacks|.*runs converted code)" -r out/run-converted out/log-converted; then echo "CHECK PASS converted code"; else echo "CHECK FAIL converted code"; cat out/run-converted/status.txt; FAILED=1; fi
V=$(adb shell pidof $P:game | tr -d '\r'); adb shell kill -11 "$V"; sleep 6
adb pull $D/files/run out/run-crash > /dev/null; cat out/run-crash/status.txt
grep -ah "CATONIX_CRASH" -r out/run-crash | grep -v " x[0-9]" | head -12
fresh; sleep 3; dump; shot 16-after-crash
if grep -q 'text="The game crashed"' out/ui.xml; then echo "CHECK PASS asks about a report"; tap "Not now"; else echo "CHECK FAIL asks about a report"; FAILED=1; fi
sleep 1; tap_like "Support"; shot 17-last-run; dump
# The translator hands over no registers here; tests/crash checks the list of calls.
if grep -q "error=CRASH detail=SIGSEGV in .*, thread " out/run-crash/status.txt && grep -q "the emulator crashed" out/ui.xml; then echo "CHECK PASS crash report"; else echo "CHECK FAIL crash report"; FAILED=1; fi
cat out/run*/loading.txt 2>/dev/null
seen
grep -E "FATAL EXCEPTION|UnsatisfiedLink|Fatal signal" out/logcat.txt | head
exit $FAILED
