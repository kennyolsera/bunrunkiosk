# Design notes: Bun & Run suite

These are the decisions the UI follows, with the reasons. They are checked against antislop-ui.

## Who uses what
| Surface | User | Job | Theme |
|---|---|---|---|
| Backoffice (web, laptop) | Store manager | Keep the menu, prices, promos and staff right; read the day's numbers | Light: used in an office or back room in daylight |
| Cashier (Android) | Cashier at the counter | Take an order and get paid fast, without mistakes | Light, high contrast: a bright counter |
| Kiosk (Android) | Customer | Order and pay alone | Brand red welcome, light menu |
| Kitchen (Android) | Cook | See what to cook next and how late it is | Dark: a kitchen screen viewed from a distance, less glare |
| Order board (Android / TV) | Waiting customer | Find their number | Dark: wall screen, numbers must pop |

## Palette (2 cores + 1 accent + status)
- Ink `#1F1A17` (text), Paper `#FAF7F2` (background), Line `#E4DCCF` (separators).
- Accent: brand red `#C62828`. Used only for the primary action on a screen (Pay, Save, Place order) and the current navigation marker.
- Status colours carry meaning only: amber `#B26A00` waiting / warning, blue `#1E5AA8` in kitchen, green `#2E7D32` ready / approved, red `#C62828` cancelled / late / declined.

## Type
- The system UI font stack (Roboto on Android, Segoe / SF on laptops). The store LAN may have no internet, so no web fonts are loaded.
- Numbers use tabular figures (`font-variant-numeric: tabular-nums`) so prices line up in columns.
- Sentence case everywhere. No letter-spaced uppercase labels.

## Shape and depth
- Radius: 6 for inputs, buttons and chips; 10 for panels and dialogs. Nothing pill-shaped except the status chips.
- Elevation only for things that float above the page (dialogs, the cashier ticket on narrow screens). Everything else is flat with a 1 px line.

## Motion
- Hover and focus transitions only, 120 ms.
- The order board highlights a newly ready number for 60 s with a static outline. There are no looping pulses.

## Icons and emoji
- No decorative emoji in UI copy.
- The product "picture" is an emoji, because the demo has no product photos. It appears only where a product image would appear (the kiosk menu and item dialog). It can be edited per product in the backoffice.
