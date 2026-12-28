#!/bin/bash
# 방금 만든 APK와 그 앱의 번호(version.json)를 $1 폴더에 담아요. 폰에 깔린 앱이 번호를 보고 새 앱인지 알아요
set -euo pipefail
out=phone/app/build/outputs/apk/release
apk="$1/school-alarm-phone.apk"
mkdir -p "$1"
cp "$out/app-release.apk" "$apk"
jq -n --argjson code "$(jq '.elements[0].versionCode' "$out/output-metadata.json")" \
  --argjson size "$(stat -c %s "$apk")" \
  --arg sha256 "$(sha256sum "$apk" | cut -d' ' -f1)" \
  --arg commit "$GITHUB_SHA" '$ARGS.named' | tee "$1/version.json"
