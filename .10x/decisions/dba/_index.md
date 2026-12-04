# DBA: index

## [DISCOVERED] Current data handling
- No database. Orders are an in-memory list on the hub (max 500) and are lost on restart.
- Order numbers 101–999 wrap around and are assigned by the hub.
- Wire format: JSON (org.json), with the order totals recomputed from the lines.
- Menu, options and prices are compile-time constants (`MenuData`).
