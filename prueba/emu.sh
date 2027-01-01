#!/bin/bash
API=$1; IMG=$2
export ANDROID_AVD_HOME=$PWD/avd; mkdir -p avd
S=$(ls -d $ANDROID_HOME/cmdline-tools/*/bin | tail -1)
yes | $S/sdkmanager "$IMG" emulator platform-tools > /dev/null 2>&1
echo no | $S/avdmanager create avd -n e$API -k "$IMG" -d pixel_5 --force > /dev/null
$ANDROID_HOME/emulator/emulator -avd e$API -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 -partition-size 4096 > emu.log 2>&1 &
PATH=$ANDROID_HOME/platform-tools:$PATH
timeout 400 adb wait-for-device; timeout 400 bash -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 3; done'
sleep 15; rm -f l; timeout 1100 python3 prueba/p.py $API
adb emu kill; sleep 5; rm -rf avd
