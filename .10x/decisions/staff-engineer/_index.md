# Staff Engineer: index

## [DISCOVERED] Conventions
- UI is built in code (no XML layouts) through `BaseActivity` helpers: tv(), solidButton(), outlineButton(), chip(), rounded(), pressable() and so on.
- Fixed palette constants in `BaseActivity`: light (RED, CREAM, INK and others) and dark (DARK_BG and others for the kitchen and board).
- Every role runs full-screen (immersive sticky) with the screen kept on. Dialogs are shown through `showImmersive()` so the system bars stay hidden.
- Store callbacks and listeners run on the main thread. Networking runs on executors.
- Java lambdas are used throughout (compiled to Java 11 source).

## Known issues for the coming work
- Emoji are used as product images and icons throughout. Review this under antislop-ui for the cashier redesign.
- The cashier mixes operations with reporting (the "All Orders" stats tab).
