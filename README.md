# Bun & Run Restaurant Suite (dummy Android app)

A demo fast-food restaurant system in one APK with four roles: **Kiosk**, **Cashier**, **Kitchen Display**
and **Order Ready Board**, plus a **cashless payment simulator**. The menu, orders and payments are all
simulated. There is no cloud backend and no real money.

## Order flow

```
Kiosk ── card/QRIS (simulated) ──────────────┐
  └─ "Pay at Counter" → Cashier: To Pay ──────┤
Cashier: New Order ── cash/card/QRIS/e-wallet ┤
                                              ▼
                                     Kitchen Display (PREPARING)
                                              │  BUMP
                                              ▼
                       Order Ready Board shows the number in green (READY)
                                              │  Cashier "Hand Over" or long-press on board
                                              ▼
                                         COLLECTED
```

| Role | What it does |
|---|---|
| 🖐️ **Self-Order Kiosk** | Eat in or take away → menu → meal and size options → review → pay by card or QRIS, or choose Pay at Counter → order number and receipt. 90-second idle reset. |
| 🧾 **Cashier (POS)** | **New Order**: fast menu grid with cash (quick-tender buttons, change due), card, QRIS or e-wallet. **To Pay**: collect payment for kiosk "pay at counter" orders. **Ready**: hand orders over. **All Orders**: order list, paid revenue and average kitchen time. |
| 🍳 **Kitchen Display** | Paid orders as tickets, oldest first. Header turns green, then amber after 4 min, then red after 8 min. Tap items to tick them off, **BUMP** when done, **Recall** to bring a ticket back. Beeps on new orders. |
| 📺 **Order Ready Board** | Customer-facing "Preparing" and "Ready, please collect" columns. Plays a chime and shows a banner when a number turns ready. Staff can long-press a number to mark it collected. |
| 💳 **Payment simulator** | Card terminal (tap, or insert + PIN), QRIS (fake QR, 60 s expiry) and e-wallet push (phone number, then customer approval). Every step has **Simulate decline** and **Cancel**, and timeouts work. |

Order numbers run from 101 to 999. Prices are in IDR with 10% PB1 tax.

## Running it

### One device (quick demo)
Open the app, keep **This device only**, and pick a role. Return to the role menu by long-pressing the logo
(kiosk and board) or tapping **Exit** (cashier and kitchen), then pick another role. All roles share the same orders.

### Several devices on the same Wi-Fi (real store setup)
1. On the kitchen tablet, choose **This device is the store hub**. The menu shows its IP address. Open **Kitchen Display**.
2. On the kiosk, cashier and board devices, choose **Connect to a hub**, enter that IP, tap **Save & Connect**, then pick the role.
3. Optional: any smart TV or laptop browser can show the board at `http://HUB-IP:8686/`.
4. Tick **Open the chosen role automatically** on dedicated devices.

Keep the app open on the hub device. Orders are kept in memory, so restarting the hub clears them.

Hub API (plain HTTP on port 8686): `GET /api/orders`, `POST /api/orders`, `POST /api/orders/{id}`, `GET /api/ping`.

## Build the APK
- **GitHub**: push to the repo. The workflow in `.github/workflows/build-apk.yml` builds `app-debug.apk`, which
  you download from **Actions → latest run → Artifacts**.
- **Android Studio**: open the folder, then choose Build → Build APK(s).
- **Command line**: `./gradlew assembleDebug` (needs JDK 17+ and the Android SDK).

Install on Android 8.0+ with `adb install app-debug.apk`, or open the file on the device.

## Code map (`app/src/main/java/com/demo/kiosk/`)
| File | Purpose |
|---|---|
| `MenuData` | Menu items, categories, meal and size options |
| `Order` | Order model, statuses, totals, JSON |
| `OrderStore`, `LocalStore`, `RemoteStore` | Order storage: on this device, or on a hub over Wi-Fi |
| `HubServer` | Built-in HTTP server and TV board web page |
| `App` | Network mode (standalone, hub or client) |
| `LauncherActivity` | Role menu and network setup |
| `KioskActivity`, `CashierActivity`, `KitchenActivity`, `ReadyBoardActivity` | The four roles |
| `PaymentSim`, `FakeQrView` | Cashless payment simulator |
| `BaseActivity` | Shared colours, full-screen mode and UI helpers |
