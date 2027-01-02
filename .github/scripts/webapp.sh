#!/bin/bash
# 홈 화면에 추가한 루틴의 흉내를 $1에 만들어요. 크롬이 만드는 웹앱처럼 루틴 주소를 맡고 있어서, 바로 열기가 이 앱을 고르는지 볼 수 있어요
set -euo pipefail
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
platform=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-6] | sort -V | tail -1)
dir=$(mktemp -d)
cat > "$dir/AndroidManifest.xml" <<'END'
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.chromium.webapk.routine" android:versionCode="1" android:versionName="1">
    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="35" />
    <application android:label="루틴" android:hasCode="false">
        <activity android:name="android.app.Activity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <activity-alias android:name=".Link" android:targetActivity="android.app.Activity" android:exported="true">
            <intent-filter android:autoVerify="true">
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="https" android:host="korassaultrifle.github.io" android:pathPrefix="/routine/" />
            </intent-filter>
        </activity-alias>
    </application>
</manifest>
END
"$tools/aapt2" link -I "$platform/android.jar" --manifest "$dir/AndroidManifest.xml" -o "$dir/made.apk"
"$tools/zipalign" -f 4 "$dir/made.apk" "$dir/aligned.apk"
keytool -genkeypair -keystore "$dir/key.p12" -storetype PKCS12 -storepass android -alias a -dname CN=test -keyalg RSA -validity 30
"$tools/apksigner" sign --ks "$dir/key.p12" --ks-pass pass:android --out "$1" "$dir/aligned.apk"
