#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
npm ci
npm test
npm run sync
xcodebuild -project ios/App/App.xcodeproj -scheme App -configuration Debug -destination 'generic/platform=iOS Simulator' -derivedDataPath build CODE_SIGNING_ALLOWED=NO build
echo "模拟器应用位于 build/Build/Products/Debug-iphonesimulator/App.app"
