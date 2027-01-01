# Changelog

## 0.1.23

Dragging a step in the step list works again. Letting go of it used to crash the app, which made
the panel disappear.

The step markers are hidden while the step list is open. They used to come back on top of it after
a change, and could catch the drag meant for a step.

In a list too long for the screen, hold the step near the top or bottom edge and the list scrolls.

## 0.1.22

Start runs the script right away. The 3-second countdown is gone, along with its setting. A run
started from inside the app still waits one second, so the app is off the screen before the first
tap.

The panel has one icon for scripts, 📂, instead of 💾 and 📂. It saves the current script, starts a
new one, loads a saved one, deletes one with ✕, discards unsaved changes, and runs groups. Its
button turns blue while there are unsaved changes.

A new 🏠 button on the panel adds a step that presses Home, just as ↩ adds one that presses Back.
It waits one second by default, so the home screen has time to appear. You can change that in the
step's settings.

## 0.1.21

The shared space from 0.1.20 is removed. Scripts are kept only on the phone again, and nothing is
sent anywhere. Scripts saved with 0.1.20 keep their steps and positions. If a phone was connected,
its saved GitHub access token is deleted from the phone the next time the accessibility service
starts, which an update normally does by itself.

## 0.1.20

Phones can now share their scripts. Connect them to the same shared space, and a script or group
changed on any phone reaches the others. Every connected phone can edit everything.

The space is a private GitHub repository of yours. On each phone, open "Shared space" from the
main screen and enter the repository and an access token for it. The screen lists the steps.
Connecting uploads the scripts already on that phone, and syncing needs no button after that: it
happens after each save, when you open 📂 or the app, and every few minutes while the
accessibility service is on.

Point positions are kept for each screen size. A script arriving from a phone with a different
screen has its points scaled to fit. Drag any that are off and press 💾: that correction stays
with your screen size, and later changes from other phones do not undo it.

If two phones change the same script's steps before they have synced, both versions are kept, the
second one as "(other version)". Deleting a script deletes it from every connected phone.

## 0.1.19

Scripts can now be put into groups that run them one after another. In the app, tap "Groups of
scripts" on the main screen, make a group, and add scripts to it in the order they should run.
The same script can appear more than once. "Start over when it ends", on by default, sends the
group back to its first script after the last one, until you press Stop.

Run a group from the app with Run, or from the panel: tap 📂, and the groups are listed under the
scripts. Tap one to run it.

A group runs the saved version of each script, so press 💾 first if you changed one on the screen.
Each script runs as many times as its own repeat count says. A script that starts over on its own
runs once per pass, so the scripts after it still get their turn. The countdown is the first
script's, and the run panel counts steps across the whole group.

## 0.1.18

In the step list, the up and down arrows are gone. Each step has a handle, ☰, on its right: hold
it and drag the step up or down. The other steps slide out of the way to show where it will land,
and letting go moves it there. As before, the change is unsaved until you press 💾.

## 0.1.17

The step markers now disappear while a script runs and come back when it ends or is stopped.
Some apps protect important buttons by ignoring any tap made while another window covers them,
and a marker sitting on a button covered it, even though taps went through the marker. Such a
button now gets pressed. The run panel still shows which step is next.

## 0.1.16

The save button on the panel is now a floppy disk, 💾, in place of the tick.

## 0.1.15

The panel has a new folder button, 📂, that lists your saved scripts. Tap one to load it in
place of what is on the screen. If you have changes you have not saved, the list warns you that
loading throws them away, and shows a "Discard changes" button. That button goes back to the
saved version of the current script. For a new script that was never saved, it removes it.

## 0.1.14

A script now starts over from step 1 when it reaches its end, and keeps going until you press
Stop. This is the default for new scripts. Scripts saved before this version still run once. To
change that, open the step list with the gear and tick "Start over when it ends", then save with
✓. Untick it to run a script only once.

Each step can have a name. Tap a step's marker and type it in the Name field at the top of its
settings. The step list shows the name in place of the gesture type, with the type underneath.
The markers on the screen still show the step number.

## 0.1.13

A script can now start from any step. Open the step list with the gear and press ▶ next to a
step, or tap a step's marker and press ▶ in its settings. The run begins at that step. If the
script repeats, every later pass starts from step 1 as usual. The countdown before the first step
still applies.

## 0.1.12

The panel has an eye button that hides the step markers from the screen and shows them again.
Hidden steps still run. Adding a step with + or ↩ shows them again, so the new step is never out
of sight.

Starting a script swaps the panel for a smaller run panel: Stop, Pause, the number of the step
that comes next out of the total (for example 3/7), and how long until it goes out, counting down
in tenths of a second. It says "now" while a gesture is going out. When the run ends or is
stopped, the normal panel comes back.

## 0.1.11

The "Tap point 1 of 1" hint is gone, because it covered the screen. Pressing + now puts the new
tap straight in the middle of the screen, and you drag it to where it belongs. Switching a step to
a type that needs more points, such as a swipe, puts those points around the middle too. The
"Place points on screen" buttons in the app are gone for the same reason.

The gear on the panel now opens a list of every step in the script. Tap a step to open its
settings, or use the arrows to move it up or down. Changes there are unsaved until you press ✓,
like any other change on the screen. To open the app itself, use the "Open the app" button at the
bottom of the list.

## 0.1.10

The step numbers on the screen now fill their markers instead of sitting small at the top, so
they are easy to read at a glance. Longer labels such as "12.3" shrink to fit. The crosshair is
gone: the middle of the number is the exact spot that gets tapped.

## 0.1.9

↩ on the panel no longer presses Back right away. It adds a **Back** step to the script, and the
run presses Android's Back button when it gets there. Like Open app, a Back step shows as a
small rectangle, marked with ↩, that never touches the screen. Tap it to change its delay or
delete it. Back is also in the list of step types.

## 0.1.8

An Open app step now always has its own marker on the screen: a small rectangle with the step
number and ↗. Tap it to edit the step, or drag it out of the way. It never touches the screen
during a run. One added in the app's step editor, which has no spot yet, starts near the middle
of the screen.

Randomise is now on by default for new steps.

✓ on the panel asks for a name before saving, filled in with the current one. Saving under a new
name renames the script. Pressing + with no script loaded no longer saves a new script straight
away: it stays on the screen only, until you press ✓ and name it.

## 0.1.7

Pinch in and pinch out are gone, and there is a new step type: **Open app**. It opens the app
you pick, or brings it to the front if it is already running. To add one from the panel, add a
tap with +, tap its marker, choose Open app and pick the app from the list. Its marker shows ↗
and stays only as a handle to tap. It does not touch the screen. The delay after it starts at two
seconds, so the app has time to come up before the next step. In the app's own step editor there
is a Choose an app button instead.

A pinch step saved by an older version turns into a tap that has to be placed again.

## 0.1.6

Tap a point on the screen to open its settings: the gesture type (tap, swipe, curved swipe, pinch
or several taps at once), the delay before the next step, how many times to repeat it, how long
the finger stays down, and a Randomise option that moves each touch a few pixels and varies the
timing a little. Delete removes the step. Switching to a type that needs more points asks you to
place them; cancelling that leaves the step as it was.

The panel has two new buttons. ↩ presses Android's Back button in the app underneath. ✓ saves.
Changes made on the screen are no longer written straight away: they stay unsaved until you press
✓, which turns teal while there is something to save. A run uses what is on the screen, saved or
not. Editing the loaded script inside the app throws away any unsaved changes from the screen.

## 0.1.5

The floating panel is now a narrow vertical strip of icon buttons instead of a wide row of
labelled ones, so it covers much less of the screen. Drag it by the grip at the top. The buttons
are add tap, start/stop, pause/resume, open the app and hide. The script name and running step no
longer show on the panel.

## 0.1.4

The panel's "+ Tap" button now works when no script is loaded. Before, it only showed a short "Load a
script first." message that was easy to miss. Now it starts a new script, loads it and goes straight
to placing the tap.

## 0.1.3

Fixes self-update failing on Xiaomi phones with "INSTALL_FAILED_INTERNAL_ERROR: Permission Denied".

Xiaomi's Android, with its default "MIUI optimization" on, refuses the install route the update
used, a PackageInstaller session, to ordinary apps. The only cure on the phone is a developer
setting. The update now opens Android's own install screen on the download instead, which Xiaomi
allows and every other phone handles the same way. The checksum and signing key are still checked
first.

## 0.1.2

Fixes self-update never offering to install on Android 8 and later. The update screen said Android
needed "Install unknown apps" for this app, and kept saying so after it had been allowed.

Before offering the install, the app asked Android whether it was allowed to install apps. For an app
that targets Android 7.1 or older, as this one deliberately does, Android answers no to that
question whatever the setting says. The app no longer asks. The install button is always there, and
Android's own installer checks the real setting: if it is off, it says so, links to it and then
carries on with the install.

## 0.1.1

**This release is signed with a different key from 0.1.0, so it cannot replace it in place.** If
0.1.0 is on a phone, uninstall it first — and uninstalling deletes the saved scripts, so copy out
anything worth keeping before you do.

0.1.0 was signed with a key belonging to this app alone. The new catalogue app refuses any download
whose signing certificate does not match its own, which is how it tells a real Fassistant release
from anything else sitting at that address, so an app on its own key could be listed but never
installed from there. Fassistant and the catalogue already share one key; this app now uses it too.
Done at 0.1.1, while one release exists and almost no phone has it, because the same change made
later costs the same uninstall on every phone.

The published release manifest also gains two fields: the package this repository installs, and the
name to show for it. The catalogue builds its list from the manifest of every Fassistant app, and
without the package name a row could only ever say "here is an app", never whether it is already on
the phone and at which version.

## 0.1.0

First build. Everything the plan called for except gesture recording, which was dropped on
request.

Measured on this phone rather than assumed: the two gesture ceilings are read from
`GestureDescription.getMaxStrokeCount()` and `getMaxGestureDuration()` at startup and written to
logcat under the `fclick` tag, and a step asking for more fingers than the phone allows is refused
with the limit in the message instead of being silently truncated.

- Accessibility service that owns everything touching the screen: the floating panel, the tap-point
  markers, the point-placing overlay and the run itself. No second service — an accessibility
  service is already bound by the system, so a foreground service would add a notification
  requirement and buy nothing.
- Six gesture kinds, all built as stroke layouts over the same `dispatchGesture` call: tap, swipe,
  curved swipe, pinch in, pinch out, and simultaneous taps on several points.
- Per-step timing — how long the gesture takes, and how long to wait afterwards — plus a pass count
  or an endless run, and a countdown before the first gesture.
- Steps are chained off the dispatch callback rather than off a clock, so a phone that takes longer
  than asked to deliver a gesture falls behind instead of overlapping gestures.
- Pause lands at the next step boundary, because a gesture cannot be interrupted once dispatched.
  The panel says so while it is waiting.
- Markers are separate overlay windows, touchable while you aim and not touchable for the length of
  a run. Without that second state a marker would swallow the very tap it is aiming — a dispatched
  gesture is a real touch, and it goes to whatever window sits at those coordinates.
- The panel has to stay touchable so Stop is reachable, so a run whose points sit under it is
  refused up front with the step number, rather than running and appearing to do nothing.
- Scripts saved as one JSON file each under `files/scripts/`, with load, rename, duplicate and
  delete. Panel size, opacity, tap-point size and the panel's own position persist.
- Permissions screen showing both gates and a deep link to each. The accessibility gate reports
  three states, not two: Android's list can say the service is enabled while the service has not
  connected, and telling those apart is the only way to explain a phone that looks configured and
  does nothing.
- `tools/setup-phone.sh` clears both gates over adb. It writes
  `enabled_accessibility_services` directly, which is what sidesteps the Android 13 restricted-
  settings dialog — and it appends to that setting rather than replacing it, so an accessibility
  tool you already rely on keeps working.
- Self-update against one configurable manifest URL, baked in at build time. Two checks before you
  are ever asked to install: the SHA-256 from the manifest, and the candidate's signing
  certificate, which has to match the running app's.
- Tagging `v<version>` builds, signs and publishes a release, then deletes older releases so only
  the newest is ever published.

### Known limits

- Points are stored in screen pixels, so a script placed in portrait will not line up in
  landscape. Rotation-aware coordinates are not in this build.
- Gesture recording is not here at all. Replaying a fixed sequence is what the app does.
- Multi-finger swipes are not offered — the multi-finger kind is simultaneous taps. Pinch and
  spread cover the two-finger movement cases.
