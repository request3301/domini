#!/bin/sh
set -eu
keys="${DOMINI_KEYS:-$HOME/.config/domini}"
tools="${ANDROID_HOME:-$HOME/Library/Android/sdk}/build-tools/35.0.0"
apk=app/build/outputs/apk/release/domini-arm64.apk
"$tools/apksigner" sign --ks "$keys/release.p12" --ks-pass "file:$keys/password" \
    --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --print-certs "$apk"
