#!/usr/bin/env bash
# Puts the emulator results in the job log, small pictures included, for when artifacts can't be stored.
cd out || exit 0
P=com.catonix.tekken7
echo "== status"; for s in status*.txt; do echo "-- $s"; cat "$s"; done; echo "== picker"; cat picker.txt 2>/dev/null
echo "== undefined instructions"; grep -aE "Undefined|Unsupported|undefined|nimplemented" logcat.txt | grep -a translation | cut -c1-200 | head; grep -a "Undefined instruction" logcat.txt | grep -oE "0x[0-9a-f]{8} " | sort | uniq -c
echo "== crashes"; grep -aE "FATAL EXCEPTION|AndroidRuntime|UnsatisfiedLink|Fatal signal|DEBUG   :|CATONIX|SDL|libmain|ndk_translation|berberis|avc: denied.*catonix" logcat.txt | cut -c1-240 | tail -150
echo "== everything the game process logged"
for pid in $(grep -aoE "Start proc [0-9]+:$P:game" logcat.txt | grep -oE "[0-9]+" | sort -u); do
    grep -aE "^[0-9-]+ [0-9:.]+ +$pid " logcat.txt | grep -avE "SDL     :|avc:|DEBUG|Unknown function is used" | cut -c1-260 | tail -120
done
grep -aE "$P" logcat.txt | grep -aE "ActivityManager|Zygote|lowmemory|died|exited" | cut -c1-240 | tail -15
echo "== not responding"; for f in anr/*; do grep -aq "tekken7:game" "$f" 2>/dev/null && { grep -a "^Subject" "$f"; grep -a -A32 '^"main"' "$f" | cut -c1-180; }; done | head -80
echo "== watch"; head -c 7000 watch.txt
echo "== emulator"; tail -n 60 emulator.log | cut -c1-240; sudo dmesg 2>/dev/null | grep -iE "oom|killed|segfault|qemu" | tail -8
echo "== tombstone"; for t in tombstones/*.txt; do [ -f "$t" ] && grep -aE "signal|Cmdline|libmain|libSDL3|adrenotools|backtrace|#0|#1" "$t" | cut -c1-200 | head -30; break; done
echo "== stdio"; tail -c 6000 run/stdio.txt 2>/dev/null
echo "== core log"; ls -la log 2>/dev/null; for f in log/*; do [ -f "$f" ] || continue; echo "-- $f"; grep -avE "CollectImageFormatInfo|\[Config\]|PRESENT_TRACE|FRAME_SLOT|RENDER_FRAME|Extension .* unavail" "$f" | cut -c1-240 > f.txt; head -n 170 f.txt; echo ...; tail -n 30 f.txt; done
python3 -c 'import PIL' 2>/dev/null || pip install -q --break-system-packages pillow
mkdir -p small; python3 - <<'PY'
import glob
from PIL import Image
for f in glob.glob('*.png'):
    try:
        im = Image.open(f).convert('RGB'); im.thumbnail((560, 560)); im.save('small/' + f[:-4] + '.jpg', quality=60)
    except Exception as e:
        print(f, e)
for f in sorted(glob.glob('*.png')):
    try:
        px = list(Image.open(f).convert('RGB').resize((320, 144)).getdata())
        print('screen', f, 'lime', sum(a < 190 and b > 170 and c < 60 for a, b, c in px), 'red', sum(a > 180 and b < 80 and c < 80 for a, b, c in px))
    except Exception as e:
        print(f, e)
for f in sorted(glob.glob('screenshots/**/*.png', recursive=True))[-6:]:
    im = Image.open(f).convert('RGB'); t = im.resize((64, 36)); px = list(t.getdata())
    print('inside picture', f, im.size, 'mean', [sum(p[c] for p in px) // len(px) for c in range(3)], 'lime pixels', sum(p[1] > 150 and p[2] < 90 for p in px))
    im.thumbnail((560, 560)); im.save('small/in-' + f.replace('/', '_')[-40:-4] + '.jpg', quality=60)
PY
echo "== pictures"; tar cz small | base64 -w 200
echo "== end"
