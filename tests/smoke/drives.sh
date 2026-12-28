# Sourced by run-emulator.sh, with adb as root: the same test program from drives. The emulator's SD card
# is picked in Android's own folder picker and read by path, then through the picker's permission.
# Then a FAT drive is mounted the way Android mounts a USB pendrive: no /storage path, only
# /mnt/media_rw for apps that may manage all files.
FAILED=${FAILED:-0}
D=/data/data/$P
verdict() { # what, the way that status.txt must name
    local st; st=$(adb shell "cat $D/files/run/status.txt" | tr -d '\r'); echo "$st" > "out/status-$1.txt"
    if grep -q "stage=SOURCE_$2" <<< "$st" && grep -q "stage=FIRST_FRAME" <<< "$st" && ! grep -q "error=" <<< "$st"; then
        echo "CHECK PASS $1: $2"
    else
        echo "CHECK FAIL $1: wanted $2, got $(tr '\n' ' ' <<< "$st")"; FAILED=1
    fi
    # The log goes on over all starts, so the last lines are this one's.
    echo "  its numbers: $(adb shell "cat $D/files/core/shadPS4/log/shad_log.txt" 2>/dev/null | grep -aoE "say_[a-z]_[0-9]+" | tail -5 | tr '\n' ' ')"
}
seen() { python3 - <<'PY'
import re
s = open('out/ui.xml', encoding='utf-8').read()
print([t for pair in re.findall(r'text="([^"]*)"[^>]*content-desc="([^"]*)"', s) for t in pair if t][:60])
PY
}
tap_like() { # pattern, tried a few times while the screen loads
    local i b
    for i in 1 2 3 4 5; do
        dump
        grep -q 'text="Wait"' out/ui.xml && { tap Wait; sleep 3; continue; }
        b=$(python3 - "$1" <<'PY'
import re, sys
s = open('out/ui.xml', encoding='utf-8').read()
for node in re.findall(r'<node [^>]*>', s):
    t = re.search(r' text="([^"]*)"', node)[1] or re.search(r'content-desc="([^"]*)"', node)[1]
    if re.fullmatch(sys.argv[1], t, re.I):
        x0, y0, x1, y1 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x0 + x1) // 2, (y0 + y1) // 2)
        break
PY
)
        [ -n "$b" ] && { adb shell input tap $b; echo "tapped /$1/"; sleep 3; return 0; }
        sleep 3
    done
    echo "nothing like /$1/ here: $(seen)"; return 1
}
fresh() { adb shell "am force-stop $P; input keyevent HOME"; sleep 2; adb shell am start -W -n $P/.MainActivity > /dev/null; sleep 5; }

echo "== drives"
for i in 1 2 3 4 5 6; do
    VOLUME=$(adb shell sm list-volumes public | tr -d '\r' | grep " mounted " | head -1); [ -n "$VOLUME" ] && break; sleep 5
done
echo "volumes: $(adb shell sm list-volumes all | tr '\r\n' '  ')"
CARD=${VOLUME##* }
[ -n "$CARD" ] || { echo "CHECK FAIL no SD card in the emulator"; FAILED=1; }
put "/mnt/media_rw/$CARD/PS4"
{
    adb shell "am force-stop $P; input keyevent HOME"; sleep 2; adb shell am start -W -n $P/.MainActivity > /dev/null; sleep 5
    tap_like "Pick folder"; seen
    tap_like "Show roots"; seen; shot 7-picker-roots
    tap_like ".*(sd ?card|virtual|usb).*"; seen
    tap_like "PS4"; tap_like "testcard"; shot 8-picker-folder
    tap_like "Use this folder"; tap_like "Allow"
    sleep 5; dump; seen
} > out/picker.txt 2>&1
shot 9-picked
play; sleep 50; shot 10-game-card; verdict card SD_CARD

fresh; for i in 1 2 3; do tap_like "Test: read the drive.*" && break; adb shell input swipe 540 1700 540 900 300; done
sleep 5; play; sleep 60; shot 11-game-picker; verdict picker USB_PICKER
echo "stand-ins: $(adb shell "du -s $D/files/drive/game | cut -f1") KB used"

# Pull the card out while the game runs.
adb shell sm unmount "${VOLUME%% *}"; sleep 8; shot 12-pulled
adb shell "cat $D/files/run/status.txt" > out/status-pulled.txt
echo "game after the pull: $(adb shell "ps -A | grep $P:game")"
fresh; shot 13-after-pull; dump; seen

# A USB pendrive as Android's volume service mounts one: group external_storage, nothing in /storage.
dd if=/dev/zero of=out/usb.img bs=1M count=40 2> /dev/null; mkfs.vfat -F 16 out/usb.img > /dev/null
adb push out/usb.img /data/local/usb.img | tail -1; rm out/usb.img
adb shell "chcon u:object_r:media_rw_data_file:s0 /data/local/usb.img; L=\$(losetup -f -s /data/local/usb.img); mkdir -p /mnt/media_rw/ABCD-1234; mount -t vfat -o rw,nosuid,nodev,noexec,uid=0,gid=1077,fmask=0007,dmask=0007 \$L /mnt/media_rw/ABCD-1234; ls -ldZ /mnt/media_rw /mnt/media_rw/ABCD-1234; dmesg | grep -iE 'loop|FAT-fs|avc.*kernel' | tail -4"
put /mnt/media_rw/ABCD-1234
adb shell "am force-stop $P; echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><string name=\"tree\">content://com.android.externalstorage.documents/tree/ABCD-1234%3Atestcard</string></map>' > $D/shared_prefs/launcher.xml; chown \$(stat -c %u:%g $D) $D/shared_prefs/launcher.xml; restorecon $D/shared_prefs/launcher.xml"
fresh; shot 14-usb; dump; seen
play; sleep 50; shot 15-game-usb; verdict usb USB_DIRECT
adb pull $D/shared_prefs/launcher.xml out/ > /dev/null
