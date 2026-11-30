# Autofill test provider

A throwaway Android autofill service that offers three fake accounts as inline suggestions, used to check Nboard's inline autofill end to end without a password manager. It is a separate Gradle project (not part of the keyboard build) and saves nothing.

```
cd tools/autofill-test && cp -R ../../gradle ../../gradlew . && ./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell settings put secure autofill_service t.afsvc/t.Svc
adb shell am start -n t.afsvc/t.Login      # tap the password field twice; chips appear above the keys
```
The autofill service must declare `android:supportsInlineSuggestions="true"` in its XML, otherwise Android never asks the keyboard for inline suggestions.
