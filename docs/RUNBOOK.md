# Runbook: Bun & Run store server (demo)

## Daily start
1. Turn on the laptop and connect it to the store Wi-Fi.
2. Run `cd server && node server.js`. Note the "Server address for Android devices" line.
3. Tablets reconnect on their own within a few seconds. The backoffice **Overview** lists each device as Connected.

## Something is wrong
| Symptom | Likely cause | Fix |
|---|---|---|
| Tablets show "Offline: reconnecting" | Server not running, the laptop asleep, or the laptop's IP changed | Start the server. Keep the laptop awake. If the IP changed, long-press the store name on each tablet, enter a manager PIN and unpair, then pair again with the new address. Reserving the laptop's IP in the router avoids this. |
| Tablet can't connect on first pairing | Firewall | Windows: allow Node.js on private networks (Windows Defender Firewall → Allow an app). macOS: allow incoming connections for node. |
| "Too many wrong attempts" | 8 wrong backoffice passwords or 10 wrong pairing codes from one address | Wait 1 or 5 minutes. |
| "Too many wrong PINs" on a till | 5 wrong PINs on that device | Wait 30 seconds. |
| Manager password lost | | Stop the server and run `node server.js --reset-admin`. |
| A tablet was lost or stolen | | Backoffice → Devices → Unpair. Its token stops working immediately. |
| Kiosk says the price changed while paying | A campaign started or ended between the quote and the payment | Staff take the order manually at the counter. The simulated payment needs no refund. |
| Port 8080 already in use | Another program | `node server.js --port 9000`, then pair the devices with that port. |

## Backups
- All data is in `server/data/bunrun.db` (plus `-wal` and `-shm` files while running).
- To back up: stop the server, then copy the `server/data/` folder.
- To start completely fresh: stop the server and delete `server/data/`. The next start re-seeds the demo data and prints new credentials.

## Health checks
- `GET http://LAPTOP-IP:8080/api/ping` returns `{"ok":true}`.
- The backoffice Overview shows late kitchen orders, orders waiting to pay, open tills with their expected cash, and device connections. It refreshes every 15 s.

## Limits (demo)
- Plain HTTP on the local network, with no TLS. Use it only on a trusted store Wi-Fi.
- One store and one server. If the laptop is off, the tablets cannot take orders: the kiosk pauses ordering and the till cannot charge.
