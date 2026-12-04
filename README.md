# Bun & Run: restaurant demo suite

A demo fast-food system with three parts:

| Part | Runs on | What it does |
|---|---|---|
| **Store server + web backoffice** (`server/`) | A laptop on the store Wi-Fi | Keeps the menu, prices, staff, promotions, orders and shifts. Managers run the store from a browser. |
| **Android app** (`app/`) | Tablets | Each tablet is one of: **kiosk**, **cashier till**, **kitchen screen**, **order ready board**. |
| **TV order board** | Any browser or smart TV | `http://LAPTOP-IP:8080/board` |

Everything is simulated: there is no cloud and no real money. The brand "Bun & Run" is invented for the demo.

## 1. Start the store server (laptop)

1. Install **Node.js 22.13 or newer** (24 LTS recommended) from nodejs.org. Nothing else is needed: no `npm install`.
2. In a terminal:
   ```
   cd server
   node server.js
   ```
3. The first run creates demo data and prints:
   - the backoffice address, e.g. `http://192.168.1.20:8080/admin/`
   - the manager sign-in (`manager@bunrun.local` and a random password)
   - demo PINs: **9999** store manager, **1111** cashier, **2222** kitchen

   Change these in the backoffice under **Staff**.
4. Windows may ask whether Node can use the network. Allow it on **private networks**, or the tablets cannot connect.

Options: `--port 9000`, `--db path/to/file.db`, `--reset-admin` (prints a new manager password). Data is kept in `server/data/bunrun.db`.

## 2. Pair each tablet

1. In the backoffice, open **Devices → Pair a device**. Choose the role (kiosk, cashier till, kitchen screen or order board) and a name.
2. Install the APK on the tablet and open it. Enter the **server address** and the **6-digit code**.
3. The tablet opens in its role and stays in it.
   - **Cashier and kitchen screens** ask for a staff PIN.
   - **Kiosk and board** have no sign-in.

To unpair or change a tablet: long-press the store name on its screen and enter a manager PIN.

## 3. A demo run

1. **Backoffice → Campaigns:** the seeded "Happy hour drinks" gives 20% off drinks on weekdays, 15:00–17:00. Edit the times so it runs now, and the kiosk shows the banner and the reduced prices within seconds.
2. **Kiosk:** order a meal, apply voucher `WELCOME10` (10% off, Rp 50.000 minimum spend), and pay by card in the simulator. You get an order number.
3. **Kiosk:** place a second order with **Pay at the counter**.
4. **Cashier** (PIN 1111): open the till with the starting cash. The kiosk order appears under **To pay**: take payment.
   - split it, for example part cash with change and part QRIS
   - ring up a counter order with a 20% discount; the manager PIN 9999 is asked at pay
5. **Kitchen** (PIN 2222): tickets turn amber after 4 minutes and red after 8. Tap items to tick them off, then **Bump**.
6. **Order board / TV:** the number moves to "Ready to collect".
7. **Cashier:** under **Ready to hand over**, tap the order. Then **Find order → Refund items**, and **Drawer → Close shift** with a cash count.
8. **Backoffice → Reports:** sales, products sold, payments (including declined attempts), promotions, staff, kitchen times, and shifts and cash. Every report has **Download CSV**.

## 4. Build the APK

Push to GitHub: the **Build** workflow runs the server tests, then builds `app-debug.apk`. Download both from **Actions → latest run → Artifacts**.

Alternatively, build the APK in Android Studio with **Build → Build APK(s)**, or run `./gradlew assembleDebug`.

## 5. How it fits together

- All prices, campaigns, vouchers, discounts and tax are worked out **on the server** (ADR-002). Devices ask for a quote and show it, so the kiosk, the till and the reports can never disagree.
- Devices poll `/api/sync` every 1.5 s. A menu or price change shows up on every tablet within a few seconds.
- **Access:**
  - managers sign in to the backoffice with email and password
  - staff sign in on tablets with a PIN, and the role decides which tablets they can use
  - every tablet is paired with a one-time code and can be unpaired from the backoffice
  - cancelling a paid order, refunds, and discounts above 10% need a manager PIN
- More detail lives in `.10x/`: the design spec, the ADRs and the reviews. The UI rules are in `DESIGN.md`. Operations are in `docs/RUNBOOK.md`.

## 6. Tests

```
cd server && npm test
```
The pricing engine has unit tests. An end-to-end API test runs a whole store day: pairing, PIN rules, quotes, kiosk and counter orders, split payment, approvals, kitchen bump, hand-over, refund, cancel, held orders, cash drawer and shift close, reports, CSV and access revocation.
