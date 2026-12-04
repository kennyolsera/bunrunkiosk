# ADR-001: A laptop store server replaces the tablet hub

**Status:** Accepted
**Date:** 2026-12-04
**Feature:** backoffice
**Author:** 10x-Team (Architect + Staff Engineer)

## Context
The backoffice needs persistent data (products, staff, promotions, orders, shifts), a web UI and authentication. Today orders live in memory on an Android tablet acting as an HTTP hub, with no auth and no persistence. The user chose a laptop on the store Wi-Fi as the server (demo scope).

## Decision
- One Node.js process (Node 22.13+, no npm dependencies) with built-in `node:sqlite`. It serves the backoffice, the device API and the public board page on port 8080.
- The Android app always connects to it.
- The tablet hub (`HubServer`, `LocalStore`, `RemoteStore`) and standalone mode are removed.

## Alternatives Considered
| Alternative | Pros | Cons | Why Not |
|---|---|---|---|
| Keep the Android hub and add a web admin to it | No laptop | Hard to build, data on a tablet, app must stay open | User chose a laptop; poor fit for a web admin |
| Rust (Axum + rusqlite) single binary | No runtime install on the laptop | Slower iteration, more code | User delegated the choice; Node is fastest to build and test, and the API contract allows a later port |
| Python (FastAPI) | Readable | pip install and an environment on the laptop | Extra install and dependency setup |
| Cloud | Remote access | Hosting, internet dependency | Overkill for a demo |

## Consequences
### Positive
- One source of truth that persists across restarts, with a single command to run.
- The backoffice and server share one language (JavaScript).

### Negative
- The laptop must be on and on the same network.
- Single-device standalone demos now also need the laptop.

### Risks
- `node:sqlite` is experimental on Node 22 and a release candidate on 24. Mitigation: only the stable core API is used (DatabaseSync, prepare, run, get, all) and Node 22.13+ is pinned in package.json engines.

## Dependencies
- Constrains the Android networking layer to the `/api` contract in the spec.
