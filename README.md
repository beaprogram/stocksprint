# StockSprint

A native Android inventory cycle count that works in airplane mode. When a count differs from the expected quantity, two consecutive matching observations from distinct people are required before reconciliation. Every accepted observation is saved in a local audit trail.

## Build and install

Set `JAVA_HOME` to a JDK 17 or newer and `ANDROID_HOME` to a local Android SDK with platform 35 and Build Tools 36.0.0. Install the APK on an Android 8.0+ device or emulator with ADB.

```sh
./scripts/test-rules.sh
./scripts/build.sh
adb install -r build/stocksprint.apk
```

The build signs a demonstration APK using a generated local certificate. The project uses standard Android views and platform SQLite. It requests no network permission.

## Demo

Record 10 for Safety light as AB. Stop the app and reopen it in airplane mode. Repeating the count as AB is rejected. An independent count of 10 by CD reconciles the discrepancy. Count 8 Locker keys and 5 Storage bins, close the cycle and save the audit CSV through Android's file picker.

The SQLite transaction records each observation and updates its item's state together. SQLite stores the finalized state so the export remains locked and repeatable. The fixture represents one fictional inventory round. Observers are represented by initials entered on the device.

Run `python3 tests/android_e2e.py --serial emulator-5554 --apk build/stocksprint.apk` against a disposable emulator. The test clears the StockSprint sandbox on that emulator before beginning.

## Recorded Android run

On the Android 35 emulator, the discrepancy survived an offline force-stop and restart. The same observer was rejected, a second observer reconciled the item, and all three items were closed. The Android file picker saved a four-row CSV with both observations for the discrepancy. [Run evidence](docs/android-evidence.json) · [Closed cycle](docs/android-cycle.png)
