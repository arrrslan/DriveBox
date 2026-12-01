# DriveBox Setup Guide (`com.arslan.drivebox`)

Follow these steps to configure **Sign in with Google** (so any user can connect their Google Drive) and your **TMDB Key**.

---

## Step 1: Enable Google Drive API & Sign in with Google

1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a project (e.g., **DriveBox**).
2. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **APIs & Services → OAuth consent screen**:
   - Choose **External** → fill in App Name (`DriveBox`), support email, and developer contact email.
   - Add Scopes:
     - `https://www.googleapis.com/auth/drive.readonly`
     - `https://www.googleapis.com/auth/drive.appdata`
   - **Important for public use ("every user can sign in")**:
     - While in **Testing** status, only Gmail accounts listed under **Test users** (up to 100 users) can sign in.
     - To let **any Google user** sign in, click **Publish App** (switches to **Production**) and complete Google's OAuth app verification for `drive.readonly` (note: `drive.readonly` is a restricted scope requiring verification for unrestricted public release).
4. Get your signing certificate SHA-1 fingerprint on Windows:
   ```powershell
   & "C:\Program Files\Android\openjdk\jdk-21.0.8\bin\keytool.exe" -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
   ```
   *(For release APKs, also add your release keystore SHA-1!)*
5. Go to **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - Application type: **Android**
   - Package name: `com.arslan.drivebox`
   - SHA-1 certificate fingerprint: paste the SHA-1 from step 4.
   - Click **Create**. Google Play Services automatically matches your Android package + SHA-1 when users tap **Sign in with Google**.

---

## Step 2: Configure Your TMDB Key

1. Get your free TMDB v3 Key at [themoviedb.org/settings/api](https://www.themoviedb.org/settings/api).
2. Choose how to supply `TMDB_KEY`:
   - **Pre-baked into the APK (zero setup for users)**:
     - Local builds: set `TMDB_KEY=your_key_here` in `d:\Drive\local.properties` (excluded from Git via `.gitignore`).
     - GitHub Actions builds: add `TMDB_KEY` under **Repo Settings → Secrets and variables → Actions** — `.github/workflows/build-apk.yml` injects it automatically into `BuildConfig.TMDB_KEY`.
   - **In-app override**: Users can also enter or override **TMDB Key** anytime under **Settings → TMDB Key**.

---

## Step 3: Build & Install on Your Android Phone

```powershell
# Build debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Install via adb
& "C:\Program Files (x86)\Android\android-sdk\platform-tools\adb.exe" install -r d:\Drive\app\build\outputs\apk\debug\app-debug.apk
```
