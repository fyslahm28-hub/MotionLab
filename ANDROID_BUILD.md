# MOTIONLAB AI — GitHub Actions Android APK Build Guide

This is a native Android (Kotlin + Jetpack Compose) project (`com.aistudio.motionlabai.vprod`). You do **not** need Android Studio installed locally to build an installable APK—GitHub Actions builds it directly in the cloud.

---

## 1. Push to GitHub

From your local project folder (or via AI Studio's **Push to GitHub** option):

```bash
git init
git add .
git commit -m "Prepare MOTIONLAB AI for GitHub Actions APK build"
git branch -M main
git remote add origin https://github.com/<YOUR_USERNAME>/<YOUR_REPO>.git
git push -u origin main
```

> **Note:** Keep `debug.keystore.base64` and `app/google-services.json` in your repository (use a **Private** repo) so the built Debug APK matches your Firebase SHA-1 fingerprint and Google Sign-In works immediately upon install.

---

## 2. Build & Download Installable APK via GitHub Actions (No Secrets Required for Debug APK)

1. Open your GitHub repository in a browser.
2. Go to the **Actions** tab.
3. Select **Build MOTIONLAB AI Android APK** on the left sidebar.
4. Click **Run workflow**.
5. Leave `build_type` as **`debug_apk`** (default) and click **Run workflow**.
6. Wait ~3–6 minutes for the workflow to finish.
7. Open the completed run, scroll down to **Artifacts**, and download **`MOTIONLAB-AI-debug-apk`**.
8. Unzip the downloaded file on your Android phone and tap **`MOTIONLAB-AI-debug.apk`** to install (enable *"Install unknown apps"* if prompted).

---

## 3. Optional: Signed Release APK / Play Store AAB

To build `release_apk` or `release_aab`, create an upload keystore once (alias **must** be `upload` to match `app/build.gradle.kts`):

```bash
keytool -genkey -v -keystore my-upload-key.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
base64 -w 0 my-upload-key.jks
```

Then go to **GitHub Repository → Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Value |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Single-line Base64 output of `my-upload-key.jks` |
| `STORE_PASSWORD` | Keystore password |
| `KEY_PASSWORD` | Key password for alias `upload` |
| `GOOGLE_SERVICES_JSON_BASE64` | *(Optional)* Base64 of `app/google-services.json` if omitted from repo |

Then run **Build MOTIONLAB AI Android APK** with `build_type` set to `release_apk`, `release_aab`, or `all`.

---

## বাংলায় সংক্ষিপ্ত নির্দেশনা (ফোনে ইন্সটল করার নিয়ম)

1. প্রজেক্টটি আপনার **GitHub (Private)** রিপোজিটরিতে পুশ করুন।
2. GitHub-এ **Actions** ট্যাবে গিয়ে **Build MOTIONLAB AI Android APK** সিলেক্ট করুন।
3. **Run workflow** বাটনে ক্লিক করে `debug_apk` রেখে রান করুন।
4. বিল্ড শেষ হলে নিচে **Artifacts** থেকে **`MOTIONLAB-AI-debug-apk`** ডাউনলোড করুন।
5. ডাউনলোড করা ZIP ফাইলটি আনজিপ করে **`MOTIONLAB-AI-debug.apk`** ফোনে ট্যাপ করে ইন্সটল করুন।
