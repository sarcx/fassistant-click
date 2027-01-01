# fassistant-click

An auto-clicker for Android. Drop tap points onto the screen, set the timing, and let the phone
drive itself.

Sideloaded onto your own phones, like its sibling [fassistant](../fassistant-android). Not on the
Play Store, so it gets to make choices a published app could not.

- **minSdk 24** (Android 7.0) — `dispatchGesture` does not exist below it, and it is the whole app
- **targetSdk 25** — deliberate, same reasoning as the sibling
- **68 KB** release APK, zero runtime dependencies beyond the Kotlin standard library

## Problem

Tapping the same spot four hundred times is work a phone should be doing for itself. The
auto-clickers that do this well are all published apps, which means ads, a subscription, an
analytics SDK, and a permission list padded out with things a tapping tool has no business asking
for. Click Assistant is the closest match for what is wanted here, so this app aims at the same
capability set — written from scratch, with nothing in it that does not serve the tapping.

Nothing was taken out of the original APK. No decompiled code, no extracted assets, no icon, no
branding. The feature list is the only thing borrowed.

## One call does all of it

Every gesture is the same `GestureDescription` handed to the same `dispatchGesture`, and the
difference between them is entirely how the strokes are laid out in time and space.

| Gesture | Points | Strokes | Shape |
| --- | --- | --- | --- |
| Tap | 1 | 1 | a path that goes nowhere; the duration is how long the finger stays down |
| Swipe | 2 | 1 | a straight path |
| Curved swipe | 3 | 1 | one path with a `quadTo` through the middle point |
| Taps at once | *n* | *n* | one zero-length path per point, all starting at t=0 |

Three steps are not gestures at all. **Back** and **Home** press Android's own buttons through
`performGlobalAction`. **Open app** starts the chosen app, or brings it to the front, through its
launcher intent. None of them touches anything, so none needs points. On screen each is a small
rectangle rather than a circle, there only so there is something to tap to edit it and to drag
out of the way.

Repeat count is a queue of gestures with each step's own delay between them. The two ceilings —
how many strokes one gesture may hold and how long it may last — are read from
`GestureDescription.getMaxStrokeCount()` and `getMaxGestureDuration()` at startup rather than
hardcoded, logged under the `fclick` tag, and shown on the main screen. A step wanting more
fingers than the phone allows is refused with the limit in the message.

Holding a finger down across more than one path (`willContinue` / `continueStroke`) needs
Android 8.0, so it is not used — every gesture here is single-path.

## The app fights its own overlay

A dispatched gesture is a real touch, not a message addressed to an app. It goes to whichever
window sits at those coordinates — including this app's own tap-point markers, which by definition
sit exactly there. Two consequences shape the code:

- **Markers are their own overlay windows**, and they are removed for the length of a run. A
  touchable marker would swallow the gesture it is aiming. Even a `FLAG_NOT_TOUCHABLE` one still
  covers the button under it, and a button that filters touches while covered (a tapjacking guard,
  common on confirm and payment buttons) ignores the tap.
- **The panel has to stay touchable** so Stop is reachable. So a run whose points sit under the
  panel is refused up front, with the step number, rather than starting and appearing to work.

Every overlay window uses `FLAG_LAYOUT_IN_SCREEN | FLAG_LAYOUT_NO_LIMITS`, so window coordinates
are raw screen pixels — the same space `dispatchGesture` works in. Without that a marker at y=0
would be a status bar's height away from where its tap lands.

## Two gates, and the Android 13 problem

| Gate | Without it | Cleared by |
| --- | --- | --- |
| Draw over other apps | no panel, no markers, no way to aim | `appops set <pkg> SYSTEM_ALERT_WINDOW allow` |
| Accessibility service | nothing works at all | `settings put secure enabled_accessibility_services <pkg>/<pkg>.ClickService` |

On Android 13 and later a sideloaded app is greyed out in the accessibility list until you go to
App info, the three-dot menu, and *Allow restricted settings* — a deliberate response to banking
trojans abusing the API. Writing the secure setting over adb sidesteps that dialog entirely,
because it never consults the list. That is what `tools/setup-phone.sh` does, and it **appends** to
the setting rather than replacing it, so an accessibility tool you already rely on keeps working.

The permissions screen reports the accessibility gate in three states, not two: Android's list can
say the service is enabled while the service has not connected, and telling those apart is the
only way to explain a phone that looks configured and does nothing.

## Getting it onto a phone

```sh
./gradlew :app:dist          # release APK, stable-named copy, and update.json, into dist/
tools/setup-phone.sh         # installs and clears both gates over adb
```

`local.properties` needs `sdk.dir`; copy `local.properties.example` and fill it in. Without a
signing key the build still works, signed with the local debug key — it just cannot produce an APK
that upgrades an installed copy in place.

Then, on the phone: **Show the panel**, open whatever you are automating and press **+**. Each
new tap starts in the middle of the screen; drag it to where it belongs, and tap it for its
settings, including an optional name. The gear lists every step, to open or reorder, and has the
"Start over when it ends" tick that makes the script loop until you press Stop. The folder
saves the script under a name, starts a new one, loads or deletes a saved one, discards the
changes you have not saved, or runs a group. Its button turns blue while there is something to save.
Groups, made in the app under "Groups of scripts", run several saved scripts one after another.
Drag the panel clear of your points, and press Start.

### Accounts and sharing

**Account and sharing** in the app signs in with an email and password. Scripts are then kept in
step on all of that person's phones, and nobody else can read them. A script or group can be moved
to a shared space, which other people join with an invite code and where every member can edit.
Each step keeps one set of positions per screen size, so moving a point on one phone leaves phones
with other screens alone.

It runs on a Firebase project, reached over plain HTTPS. To set one up:

1. On console.firebase.google.com, create a project. Analytics is not needed.
2. Under Authentication, turn on the Email/Password sign-in method.
3. Under Firestore Database, create a database named `(default)`, in production mode.
4. On its Rules tab, replace everything with `firestore.rules` from this repository and publish.
5. Put the project ID and the Web API key, from the project settings, in `gradle.properties`.

Without step 5 the button is not shown. `firestore.rules` is the only thing that keeps people's
scripts apart, so change it together with `FirebaseTest`, which runs against Firebase's emulator:

    firebase emulators:exec --project demo-fclick "./gradlew :app:testDebugUnitTest --rerun-tasks"

Scripts live as one JSON file each under `files/scripts/`, readable with
`adb shell run-as dev.todor.fassistantclick`.

## Why targetSdk 25

Same trick as the sibling: `compileSdk` and `targetSdk` are independent, so the app is built
against Android 16 while opting out of behaviour changes gated on the level it targets. Here that
buys no runtime notification permission and no foreground-service type to declare. Android 15 and
16 refuse to install anything below targetSdk 24, so 25 clears the floor by one.

There is no foreground service at all. An accessibility service is already bound by the system and
long-lived, so a second one would add a notification requirement and buy nothing. The ongoing
notification during a run is posted directly by the accessibility service, and exists for the one
case the panel cannot cover: an endless run whose panel has been dragged half off the screen.

## Out of scope

- The Play Store.
- Gesture recording. Replaying a fixed sequence is what this does; recording a live interaction
  with another app would need to observe touches without consuming them, which the accessibility
  API does not appear to offer.
- Anything that needs root: input injection outside the accessibility API, silent install.

## Unknowns

Two things could not be settled without a phone in hand, and both are worth checking on first
install:

1. **Is a targetSdk 25 accessibility service offered in the Accessibility list on Android 13+?**
   Nothing in the documentation says the enumeration filters on target level, and the adb route
   writes the setting without consulting that list — but the sibling repo learned that a low
   `targetSdk` buys less than the docs imply. If it turns out not to be listed, raise
   `targetSdk` to 28; it costs nothing this app relies on.
2. **Does removing the markers during a run fix every button that ignored our taps?** It should
   for buttons that refuse a touch when something covers the spot touched. The panel stays on
   screen, so a button that refuses touches while anything covers any part of its app would still
   ignore them.

## Status

Builds and passes lint. Not yet run on a phone.

Execution plan: https://claude.ai/code/artifact/6b1ea71c-0165-4e02-a9d6-98618d3e01b6
(source: `docs/fassistant-click-plan.html`)
