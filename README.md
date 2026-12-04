# Gate Glide 4.0 (Android)

500 levels, AdMob ad after each completed level, "Remove ads" through Google Play Billing.

## Get an APK without installing anything (GitHub)
1. Create a new repository on github.com.
2. Upload the CONTENTS of this folder, including the hidden .github folder.
   (If the web upload skips .github: Add file > Create new file, name it .github/workflows/apk.yml and paste the contents.)
3. Open the Actions tab, wait for "Build APK" to turn green, download GateGlide-apk, unzip it and install app-debug.apk.

## Or Android Studio
Open this folder, let it sync (internet needed), then Build > Build APK(s).

## Before you publish on Google Play
1. AdMob: create the app and an Interstitial ad unit. Put your two ids in app/src/main/res/values/ads.xml.
   Keep the TEST ids while testing. Tapping your own real ads can get the account suspended.
2. AdMob > Privacy & messaging: create the consent message (required for Europe/UK users).
3. Play Console: create a one-time product with id remove_ads, price US$4.99 or 5.00, and activate it.
   For a subscription instead: set SUBSCRIPTION = true in Store.java and create a subscription with id remove_ads.
4. Purchases only work when the app is installed from a Play testing track (add yourself as a license tester).
5. Choose your own applicationId in app/build.gradle (it can never change after the first upload).
6. Build a signed App Bundle: Android Studio > Build > Generate Signed App Bundle. The debug APK cannot be uploaded.
7. Fill in Play's Ads declaration, Data safety form, target audience and add a privacy policy link.
