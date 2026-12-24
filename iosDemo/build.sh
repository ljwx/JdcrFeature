#!/bin/bash
# 仅构建本机的 Apple Silicon 模拟器应用，不安装、不改模拟器状态。
set -euo pipefail
src="$(cd "$(dirname "$0")" && pwd -P)"
cd "$src/.."
./gradlew -PknDemo :toolbridge:linkDebugFrameworkIosSimulatorArm64 "$@"
fw="$PWD/toolbridge/build/bin/iosSimulatorArm64/debugFramework/ToolBridgeDemo.framework"
dir="$src/build"
app="$dir/KNCheck.app"
sdk="$(xcrun --sdk iphonesimulator --show-sdk-path)"
mkdir -p "$app" "$dir/ModuleCache"
cp "$src/Info.plist" "$app/Info.plist"
xcrun --sdk iphonesimulator swiftc \
    -sdk "$sdk" -target arm64-apple-ios18.5-simulator \
    -parse-as-library -module-name KNCheck -module-cache-path "$dir/ModuleCache" \
    -F "$(dirname "$fw")" -framework ToolBridgeDemo \
    -framework UIKit -framework Foundation -framework WebKit \
    -framework CoreGraphics -framework CoreText -framework CoreImage \
    -framework QuartzCore -framework Metal -framework MetalKit -framework Accelerate \
    -framework AVFoundation -framework AudioToolbox -framework CoreMedia \
    -framework CoreVideo -framework CoreAudio -framework CoreBluetooth \
    -framework Photos -framework CoreLocation -framework UserNotifications \
    -framework UniformTypeIdentifiers -framework Security -framework SystemConfiguration \
    -framework CoreMotion -framework ImageIO -framework VideoToolbox \
    -Xlinker -ObjC -Xlinker -dead_strip -lc++ -lz -lsqlite3 -liconv \
    "$src/KNCheck.swift" -o "$app/KNCheck"
# Only copy optional resource bundles. The static framework is already linked.
for resource in "$fw"/*.bundle "$fw"/compose-resources; do
    if [[ -d "$resource" ]]; then
        ditto "$resource" "$app/$(basename "$resource")"
    fi
done
codesign --force --sign - --timestamp=none "$app"
printf '%s\n' "$app"
