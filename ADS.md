# Gate Glide: real ads

## The three downloads GitHub Actions makes
| Artifact | Ads shown | Use it for |
|---|---|---|
| GateGlide-test-apk | Google test ads | Checking that every ad type works |
| GateGlide-real-ads-apk | Your AdMob units | Installing on your phone |
| GateGlide-play-bundle | Your AdMob units | Uploading to Google Play (needs your own key) |

The test APK and real-ads APK may be signed differently. Uninstall one before installing the other.

## Where each ad appears
- Banner: bottom of the screen
- Interstitial: after a level is cleared
- Rewarded: "Watch ad" on the home screen (+100 coins) and on a failed level (+5 moves or +30 seconds, once per attempt, not level 500)
- Rewarded interstitial: bonus offer after every 5th level (+150 coins, with "No thanks")
- Native: pause screen
- App open: returning after 30 seconds or more away

## Create your upload key (once)
    keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
Use the same password for the store and the key. Keep the file and password safe, and never commit upload.jks.

In PowerShell, copy it as text:
    [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\upload.jks")) | Set-Clipboard

GitHub repo > Settings > Secrets and variables > Actions, add:
- KEYSTORE_BASE64 : the pasted text
- KEYSTORE_PASSWORD : your password

Without these secrets the real-ads APK still builds, signed with a temporary test key.

## Before real ads fill
1. AdMob > Privacy & messaging: create and publish the consent message.
2. AdMob > Settings > Test devices: add your phone, so you can try your real units safely. Never tap your own live ads.
3. Publish the app on Google Play, link it in AdMob, and pass the app readiness review. Until then real ads are limited or may not show.
