# Bun & Run — Self-Order Kiosk (dummy Android app)

A dummy fast-food self-order kiosk app for demos, UI testing and kiosk-hardware trials.
Everything is local and simulated: no backend, no network calls, no real payments.

## Flow

1. **Welcome**: choose *Eat In* or *Take Away*.
2. **Menu**: a category rail (Popular, Burgers, Chicken, Sides, Drinks, Desserts, Breakfast) and a responsive item grid.
   Tap an item to choose a meal upgrade or size and the quantity.
3. **Your Order**: change quantities, remove items, see the subtotal, 10% PB1 tax and total.
4. **Payment**: simulated card reader, a QRIS screen with a fake QR code (auto-approves after 20 s, or tap
   *Simulate Successful Payment*), or *Pay at Counter*.
5. **Done**: order number (E### for eat in, T### for take away), receipt, and an automatic return to the
   start screen after 30 s.

Kiosk touches: full-screen immersive mode, screen kept on, a 90-second idle timeout that clears
the order, and a "Start Over" button on every screen. Prices are in IDR.

## Build the APK

### Option A: Android Studio (easiest)
1. Open this folder in Android Studio (File → Open).
2. Let Gradle sync. It downloads Gradle 8.11.1, AGP 8.7.3 and SDK 34 automatically.
3. Choose **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
4. The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

### Option B: command line
Requires JDK 17+ and the Android SDK, with `ANDROID_HOME` set or a `local.properties` containing `sdk.dir=...`.
```
./gradlew assembleDebug
```

### Option C: GitHub (nothing to install)
Push this folder to a GitHub repository. The included workflow (`.github/workflows/build-apk.yml`)
builds the APK on every push. Download it from the run's **Artifacts** section in the Actions tab.

## Install
Copy the APK to an Android 8.0+ phone or tablet, open it, and allow "Install unknown apps" when prompted.
Or run `adb install app-debug.apk`.

## Customize
Everything lives in `app/src/main/java/com/demo/kiosk/MainActivity.java`:
- `MENU`: items, emoji, prices, and which items appear under "Popular"
- `MEAL_OPTS`, `SIDE_OPTS`, `DRINK_OPTS`: add-ons and sizes
- The palette constants at the top of the file, plus `TAX_RATE` and `IDLE_TIMEOUT_MS`
