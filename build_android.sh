#!/bin/bash
# Build the Rabbithole APK from app-source/. Signing: see README (Building).
# Toolchain lives in ~/android-toolchain (JDK 17, Android SDK 35, NDK 24.0.8215888, CMake 3.22.1).
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TC="$HOME/android-toolchain"
export JAVA_HOME="$(ls -d "$TC"/jdk-17*/Contents/Home | head -n1)"
export ANDROID_HOME="$TC/sdk"

cd "$HERE/app-source"
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > local.properties
./gradlew --no-daemon assembleRelease
cp app/build/outputs/apk/release/app-release.apk "$HERE/Rabbithole.apk"
ls -lh "$HERE/Rabbithole.apk"
