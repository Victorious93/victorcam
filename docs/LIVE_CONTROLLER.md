# Live controller

Labels: [Certain] read in the code or covered by a unit test, [Likely] strong inference, [Guessing] not checked.

Control the feed while another app is in front. For your own content, privacy testing and demos only (the disclosure banner and the hook gates are unchanged).

## Surfaces

| Surface | What it does | Needs |
|---|---|---|
| Floating bubble | Draggable ring that opens a panel: Pause/Resume, Blank/Unblank, switch source, five preset slots (tap loads, long-press saves) | "Display over other apps" (`SYSTEM_ALERT_WINDOW`), granted by the user in Settings |
| Notification | Ongoing notification with Pause/Resume, Blank/Unblank and Close | The controller service; Android 13+ also needs the notifications permission to be visible |
| Quick Settings tile | Tap toggles Live and Paused. Opens VictorCam when it holds no feed | The user adds the tile from the Quick Settings edit screen |
| In-app card | Permission flow, show/hide controller, the five presets (Save, Load, Clear) | Nothing extra |

The bubble, notification and tile are all views over one `FeedController` (package `controller/`). They never start a camera or capture on their own.

## Permission flow [Certain]

`ControllerSetup.nextStep`: accept the disclosure, then grant "Display over other apps" (the card opens `ACTION_MANAGE_OVERLAY_PERMISSION` for this package), then allow notifications (optional), then ready. Without the overlay permission the service still runs and the notification and tile still work; only the bubble is missing. Coming back from Settings re-checks the permission and adds the bubble to a running service.

New permissions: `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE_SPECIAL_USE` (the controller service is a foreground service of type `specialUse`; the existing screen-capture service is only alive during a capture, so it could not carry the notification). Nothing else was added.

## States [Certain]

`FeedModeMachine` (pure): `OFFLINE` (the main screen holds no feed), `IDLE`, `LIVE`, `PAUSED`, `BLANK`. Toggle: LIVE to PAUSED to LIVE, BLANK to LIVE, IDLE starts. Blank works from LIVE or PAUSED; unblank always returns to LIVE. Choosing a source or a preset ends LIVE. A failed start falls back to IDLE with a message. In OFFLINE every command just asks to open VictorCam.

Pause freezes in place for video, looping clip and network sources (`PausableFeedSource`, ExoPlayer pause). Other sources are stopped and started again on resume. Blank pauses the same way and pushes a black frame. The screen-region source needs the system capture consent, so the controller cannot restart it and asks you to open VictorCam.

## Quick presets [Certain]

Five slots, stored in app-private SharedPreferences (`victorcam_quick_presets`), the same style as the disclosure and scrcpy flags. A preset is a name plus a flat map of settings. Built-in namespaces: `source.*` (kind, uri, url, crop) and `overlay.*` (text, logo, timestamp). Other features add a `PresetSettingsProvider` with their own namespace (for example `effects`, `stream`) via `PresetSettingsRegistry.register`, and their keys ride along with no schema change. Unknown keys are kept when read and written. The text format (`VCQP1`, percent-escaped, damaged lines skipped) is in `QuickPresetCodec`.

Quick presets are separate from the Room feed library; they are meant for one-tap switching.

## Limits [Certain unless noted]

- The controller drives the feed the main screen holds. If Android closes VictorCam's screen, the state becomes OFFLINE and the controller can only open the app. [Likely] Leaving the app with Home keeps the feed.
- The overlay is built from plain views (no Compose inside the service) to avoid lifecycle plumbing.
- Not run on a device: the bubble drag, panel, notification actions, tile, permission screen, and ExoPlayer pause. Only the pure logic (state machine, codec, settings maps, controller with a fake host, placement maths) is unit tested.
