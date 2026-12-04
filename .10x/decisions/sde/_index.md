# SDE: index

## [DISCOVERED] What is built (restaurant suite v2)
- Kiosk: eat in or take away, menu with categories, meal and size options, cart, card/QRIS/pay-at-counter, order number and receipt, 90 s idle reset.
- Cashier: tabs New Order, To Pay, Ready, All Orders. Cash with quick tender and change; card, QRIS and e-wallet through PaymentSim.
- Kitchen display: tickets sorted by age with colour thresholds (4 and 8 min), tick-off items, bump, recall, beep.
- Ready board: Preparing and Ready columns, banner and chime, long-press to mark collected. A web version is also served at the hub's `/`.
- PaymentSim: card (tap, or insert + PIN), QRIS (60 s), e-wallet push (45 s), with decline and cancel paths.

## Not verified
- Never compiled against the real Android SDK here. Type-checked against hand-written API stubs only. CI on GitHub is the first real build.
