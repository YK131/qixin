#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
command -v xcodebuild >/dev/null || { echo "需要 macOS 和 Xcode 26+" >&2; exit 1; }
npm ci
npm test
npm run sync
tmp=$(mktemp -d)
mkdir -p "$tmp/Payload" build
xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Release \
  -destination 'generic/platform=iOS' -derivedDataPath "$tmp/derived" \
  CODE_SIGNING_ALLOWED=NO -quiet build
app="$tmp/derived/Build/Products/Release-iphoneos/App.app"
test -s "$app/public/weather.js"
for bundle in "$app" "$app/PlugIns/QixinWidgets.appex"; do
  executable=$(/usr/libexec/PlistBuddy -c 'Print CFBundleExecutable' "$bundle/Info.plist")
  xcrun lipo "$bundle/$executable" -verify_arch arm64
done
ditto "$app" "$tmp/Payload/App.app"
ipa="Qixin-0.24.0-Campus-unsigned.ipa"
ditto -c -k --keepParent --norsrc "$tmp/Payload" "$tmp/$ipa"
unzip -tq "$tmp/$ipa"
mv "$tmp/$ipa" "build/$ipa"
shasum -a 256 "build/$ipa"
cmp www/campus.js "$app/public/campus.js"
test "$(/usr/libexec/PlistBuddy -c 'Print CFBundleShortVersionString' "$app/Info.plist")" = "0.24.0"
