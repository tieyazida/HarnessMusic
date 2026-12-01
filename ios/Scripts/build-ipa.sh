#!/usr/bin/env bash
# 构建未签名 IPA。需要 macOS + Xcode。
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$PWD"
BUILD="$ROOT/build"
SCHEME="HarnessMusic"
PROJECT="HarnessMusic.xcodeproj"

rm -rf "$BUILD"
mkdir -p "$BUILD"

echo "==> archive (unsigned)"
xcodebuild \
  -project "$PROJECT" \
  -scheme "$SCHEME" \
  -configuration Release \
  -sdk iphoneos \
  -derivedDataPath "$BUILD/DerivedData" \
  -archivePath "$BUILD/HarnessMusic.xcarchive" \
  CODE_SIGNING_ALLOWED=NO \
  CODE_SIGNING_REQUIRED=NO \
  CODE_SIGN_IDENTITY="" \
  archive

APP="$BUILD/HarnessMusic.xcarchive/Products/Applications/HarnessMusic.app"
if [ ! -d "$APP" ]; then
  echo "archive 里找不到 HarnessMusic.app" >&2
  exit 1
fi

echo "==> package ipa"
PAYLOAD="$BUILD/Payload"
rm -rf "$PAYLOAD"
mkdir -p "$PAYLOAD"
cp -R "$APP" "$PAYLOAD/"
(cd "$BUILD" && zip -qry "HarnessMusic-unsigned.ipa" "Payload")

echo "==> done: $BUILD/HarnessMusic-unsigned.ipa"
du -h "$BUILD/HarnessMusic-unsigned.ipa"
