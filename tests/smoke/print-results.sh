#!/usr/bin/env bash
# Puts the emulator results in the job log, small pictures included, for when artifacts can't be stored.
cd out || exit 0
echo "== status"; cat status.txt 2>/dev/null
echo "== crashes"; grep -aE "FATAL EXCEPTION|AndroidRuntime|UnsatisfiedLink|Fatal signal|DEBUG   :|CATONIX|SDL|libmain|avc: denied.*catonix" logcat.txt | cut -c1-240 | tail -150
echo "== stdio"; tail -c 6000 run/stdio.txt 2>/dev/null
echo "== core log"; ls -la log 2>/dev/null; for f in log/*; do echo "-- $f"; head -c 9000 "$f"; echo; echo ...; tail -c 9000 "$f"; done
command -v convert > /dev/null || sudo apt-get -q install -y imagemagick > /dev/null
mkdir -p small; for f in *.png; do convert "$f" -resize '480x480>' -quality 60 "small/${f%.png}.jpg"; done
echo "== pictures"; tar cz small | base64 -w 200
echo "== end"
