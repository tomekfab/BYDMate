# Floating widget: three fixed buttons, real range first

Status: approved by the user on 2026-12-12 (layout A, plus a heat button).

Mockups: [BYDMate redesign canvas](https://claude.ai/artifact/8oThGyGxPQZVrrtYMKR3Vu), row "Widget 6.9" (boards: over navigation, layouts and states, Settings).

## Problem

The user wants one tap from the widget to open Waze with Pocket Casts or Waze with Spotify in the car's own split, and one tap to warm the driver seat and the steering wheel. Today the widget can only do this through settings the user does not want:

- a left-third tap zone with a configurable action (`WidgetPreferences.LeftTapMode`, `WidgetController.handleLeftTap`), and
- a slide-out panel of 4 buttons that fire "Button press" automation rules (`WidgetButtonPanel`, `TrackingService.fireAutomationButton`).

A plain tap toggles that panel when buttons are on, and a double tap opens BYDMate. The widget body is still the old three rows (trip, energy, service), not the real-range layout from the 6.7 canvas.

## Decision

1. **Layout A.** The widget is 316 × 155 dp. The info area is on the left. Three buttons are stacked in a column on the right, each 100 × 43 dp.
2. **Two split buttons.**
   - Button 1 starts `SplitPair(narrow = Pocket Casts, wide = Waze)`.
   - Button 2 starts `SplitPair(narrow = Spotify, wide = Waze)`.
   - Both go through `SplitSessionManager.start`, so they use the split mechanism set under Settings → Split screen (Native split on the user's car).
   - Every tap starts the pair. A split button never closes the split.
   - Each button shows Waze's icon and the second app's real launcher icon, read from `PackageManager`, plus a short label.
   - When an app is not installed, its button is dimmed, says "Not installed", and does nothing.
3. **Seat + wheel button.**
   - "On" means the driver seat heating level is above 0, or the steering wheel heating is on.
   - While it is on, the button is highlighted (green border, label "Heat on").
   - A tap when it is off sets driver seat heating to level 1 and turns on wheel heating.
   - A tap when it is on turns both off.
   - It uses the commands Automate already sends (`LevelFamily.SEAT_HEAT_DRIVER`, `方向盘加热` / `关闭方向盘加热`) through `ActionDispatcher`.
4. **Tap anywhere else opens BYDMate,** on a single tap with no delay. The double-tap wait goes away.
5. **No voice state.** The widget no longer shows "Listening" or the snake border. The voice assistant has its own panel.
6. **Removed:**
   - the left-tap zone and its three settings;
   - the slide-out button panel and its icons;
   - the "Button press" trigger in Automate. Existing rules that use it stay listed but no longer fire.
   Saved keys are deleted once, on upgrade.
7. **Kept:** drag to move, drag to the bin to turn off, long tap to hide until BYDMate opens, size, opacity, the hide rules.
8. **New body, from the 6.7 canvas:**
   - The hero is the real range, with its battery and petrol parts and this drive.
   - Inside temperature, battery temperature and 12 V show only as a warning line, with an amber or red border.
   - Electric cars show the battery line only.
   - Visual tokens are the ones in `2026-12-08-real-range-redesign.md`.
9. **Fixed in code.** `QuickSplitShortcut` grows a second pair. There are no settings to pick apps or heat levels.

## Risks

- **Screen density is not measured.** The mockups assume 1.5 px per dp, and the car was offline when this was written.
- **The adjacent launch on the 50/50 split is not yet confirmed on the car (6.8).** Both split buttons depend on it.
- **Spotify's package is assumed** to be `com.spotify.music`.
- **Wheel heating state is read from the daemon,** not from the data snapshot. If the read fails, the highlight follows the seat level only.
