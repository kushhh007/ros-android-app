# ROS Bot Controller (Android)

Android app that drives the mecanum rover over Wi-Fi. You give it a target as a distance and an
angle, and it sends the move to the rover and shows where the rover says it ended up.

**Version 1.2** | Android 8.0 or newer | Kotlin, Jetpack Compose

ABORT is confirmed on the real rover (1.1). The 1.2 additions are tested with unit tests and a simulated
robot only.

## Safety

- Test ABORT with the **wheels off the ground** before driving.
- ABORT needs a working Wi-Fi connection. Keep someone near the rover's power switch.
- The rover drives straight to each target and does not detect obstacles.
- There is no password: anyone on the same network can drive the rover.

## Features

- **Manual control:** send one move (radius and angle), see the reached position and the error.
- **Return to origin:** one button drives back to (0, 0). It does not restore the starting direction.
- **Automation:** type a list of points or load it from Excel, run it in order, compare target and actual.
- **CSV export** of the automation results.
- **ABORT** stops the running move and drops the remaining points.
- **Log** shows errors and messages from the robot.
- **Shutdown** powers off the Raspberry Pi.

## Install

Copy the APK to the phone, uninstall any older version, then tap the APK. Allow installing from
this source if Android asks.

## Use

1. Start ROS on the rover: `ros2 launch mecanum_bot bringup.launch.py`
2. Put the phone on the same Wi-Fi as the rover.
3. Enter the Pi's IP address in the app and press Connect.
4. **One move:** enter radius (cm) and angle (degrees), then press MOVE ROBOT.
5. **Several moves:** swipe to the automation page. Type a point and press **+**, once per point, or
   press Load Excel and pick a file. Then press Send.

The wait is the pause in seconds after reaching a point; empty means none. Tap a point to remove it.
Points can be added after an Excel file; loading a file replaces the list. Send always runs the whole
list from the first point. The list is locked while it runs.

Positions are absolute: the centre is where the rover was when ROS started, and 0 degrees is the way
it was facing. The rover refuses targets beyond 400 cm by default.

### Excel format

`.xls` or `.xlsx`, first sheet, row 1 is a header:

| Sl No | Radius (cm) | Angle (deg) | Delay (s) |
|---|---|---|---|
| 1 | 50 | 0 | 2 |
| 2 | 100 | 90 | 0 |

## Build

Needs JDK 17 or 21 (25 is too new for this Gradle) and the Android SDK (platform 36). Easiest is to open this folder in Android Studio.
From a terminal:

```sh
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest
```

A build from another machine is signed with a different debug key, so uninstall the
original app before installing it.

## Layout

| File (`app/src/main/java/com/example/androidrosapp/`) | Role |
|---|---|
| `MainActivity.kt` | Wi-Fi pinning, app shell, connection bar, discovery / shutdown / log dialogs |
| `ManualControlScreen.kt` | Page 1: single radius/angle move, telemetry |
| `AutomatedControlScreen.kt` | Page 2 (swipe): Excel import, step table, CSV export |
| `MainViewModel.kt` | State, mDNS discovery, commands, log parsing, CSV report |
| `RosRepository.kt` | OkHttp WebSocket to rosbridge |
| `RosMessages.kt` | JSON message types |

## Protocol

WebSocket `ws://<ip>:9090` (rosbridge). mDNS service type: `_rosbridge._tcp.`
All topics are `std_msgs/String` whose `data` is a JSON document.

| Topic | Direction | `data` |
|---|---|---|
| `/polar_move_cmd` | app -> robot | `{"radius":100.0,"angle":45.0}` (cm, degrees) |
| `/polar_move_cmd` | app -> robot | `{"steps":[{"slNo":1,"radius":50.0,"angle":90.0,"delaySeconds":2}]}` |
| `/sys_command` | app -> robot | `STOP` or `SHUTDOWN` (plain text) |
| `/robot_feedback` | robot -> app | `{"moved_radius":..,"moved_angle":..,"error_vector":..,"log_message":"..","error":".."}`, all optional |

`log_message` may be `PSOC:<ERR|WRN|...>:<module>:<text>` or free text.

Excel import (`.xls`/`.xlsx`): first sheet, row 1 is a header, columns
`Sl No | Radius (cm) | Angle (deg) | Delay (s)`.

## Changes since the original APK

**1.2**

- Points can be typed into the automation list with **+**, and removed by tapping them.
- RETURN TO ORIGIN button on the manual page.
- MOVE ROBOT needs a number in both boxes. An empty box used to count as 0, so pressing it after ABORT
  drove the robot to its origin.
- The list is kept when connecting or disconnecting, and old results are cleared by Send.
- A step that ends exactly at the origin is recorded. It used to be skipped, which put every later result
  one row too high.
- The result of a manual move is no longer written into a loaded list.

**1.1**

- ABORT publishes `STOP` on `/sys_command`. It used to send a move to (0, 0), which a moving robot
  ignored and an idle one obeyed by driving to its origin.
- Topics are advertised on connect. rosbridge otherwise creates the publisher on the first message,
  which can be lost before the robot is matched to it.
- The robot's `error` text is shown and logged, unknown JSON fields are ignored, and an error no longer
  counts as a completed automation step. Identical feedback messages are no longer merged.
- No crash after 50 log lines on Android 14 and older.
- **Log** button in the top bar opens the diagnostics dialog.
- Connect works again after the robot closes the connection; late events from an old connection are ignored.

## Known issues

- Radius and angle errors are shown as a percentage of the target. For angles this is misleading: it
  depends on the direction, goes wrong around 0/360 degrees and for negative targets, and a target of 0
  is shown as "-" (0.00% in the CSV). Compare the target and actual values instead.
- The manual page compares the last position with what is typed in the boxes, not with the move sent.
- "Actual" values are the rover's own estimate (wheels and IMU), so wheel slip does not show.
- `error_vector` is centimetres on the robot side, but the app stores it as a percentage (not displayed).
- The app does not notice a silent Wi-Fi drop by itself; the robot does after about 20 s and then stops.
- An empty or non-numeric Excel cell is not reported: an empty one counts as 0, so it can send the robot
  to its origin, and text makes the import stop at that row without a message.
- Nothing in `ros2_ws` advertises `_rosbridge._tcp`, so scanning finds no robot. Use the IP address.

## Origin of this source

Reconstructed from `ROSBOT CONTROLLER_Vfin.apk` (package `com.example.androidrosapp`, version 1.0).
Names, text, layout and behaviour come from the APK. Comments, tests and this README were written
afterwards, because an APK does not contain the originals.
