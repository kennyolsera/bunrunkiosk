# Architect: index

## [DISCOVERED] Current architecture
- One APK, five Activities: LauncherActivity (role menu and network setup), KioskActivity, CashierActivity, KitchenActivity, ReadyBoardActivity. PaymentSim is an overlay dialog.
- `OrderStore` abstraction:
  - `LocalStore`: in-memory, used in standalone and hub mode
  - `RemoteStore`: HTTP client that polls the hub every 1.5 s
- `HubServer`: hand-rolled HTTP/1.1 server on the hub Android device, port 8686. Endpoints: GET/POST /api/orders, POST /api/orders/{id}, GET /api/ping. GET / serves a TV board page.
- Order lifecycle: AWAITING_PAYMENT → PREPARING → READY → COLLECTED, with CANCELLED from the first two.
- The menu is static in `MenuData`. Prices are snapshotted into order lines.
- No authentication. No persistence.

## Features
- [backoffice](backoffice.md): not yet designed
