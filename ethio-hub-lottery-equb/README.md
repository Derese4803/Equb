# Ethio Hub / ኢትዮ ሃብ (Lottery & Online Equb)

Complete Android application (`com.alemu.phonesync`) + Google Apps Script backend (`Code.gs`) featuring **Lottery** and **Private Online Equb** tabs, 4-digit SMS phone verification, Admin moderation dashboard, and GitHub Actions APK auto-build.

## Repository Structure

```text
ethio-hub-lottery-equb/
├── .github/workflows/build-apk.yml     # Automatic APK build on GitHub push
├── google-apps-script/
│   └── Code.gs                         # Backend web app script for Google Sheets
└── android-app/
    ├── build.gradle.kts
    ├── settings.gradle.kts
    ├── gradle.properties
    └── app/
        ├── build.gradle.kts
        └── src/main/
            ├── AndroidManifest.xml
            └── java/com/alemu/phonesync/MainActivity.kt
```

## Setup Instructions

1. **Deploy Google Apps Script:**
   - Open your Google Sheet → **Extensions → Apps Script**.
   - Paste `google-apps-script/Code.gs`.
   - Click **Deploy → New deployment → Web app** (*Execute as: Me*, *Who has access: Anyone*).
   - Copy the generated `/exec` URL into `SYNC_URL` in `MainActivity.kt` if using a new spreadsheet.
2. **Build APK via GitHub Actions:**
   - Upload all files in this folder to a GitHub repository.
   - Open the **Actions** tab on GitHub and download `EthioHub-Lottery-Equb-debug-apk`.
