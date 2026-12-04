# CTO: index

## [DISCOVERED] Current stack
- Native Android app, Java 11, no third-party libraries. AGP 8.7.3, Gradle 8.11.1, compileSdk/targetSdk 34, minSdk 26.
- Original demo brand "Bun & Run". No real restaurant trademarks are used.
- No backend service. Orders live in memory on an Android "hub" device.
- Repo: github.com/kennyolsera/bunrunkiosk (CI builds a debug APK).

## Decisions
- 2026-12-04, backoffice: product purpose is **demo / prototype** (user choice A). Optimise for ease of running and showing the full flow, not production hardening. Real payments are out of scope.

## Features
- [backoffice](backoffice.md): in brainstorming
