"""Verify the v1 migration and a real CSV cycle on a dedicated emulator."""
import argparse
import csv
import io
import json
from pathlib import Path
import shlex
import sys

from android_e2e import Device, PACKAGE


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--adb", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", required=True)
    parser.add_argument("--evidence-image", type=Path)
    args = parser.parse_args()
    device = Device(args.adb, args.serial)
    fixture = Path(__file__).resolve().parent.parent / "examples" / "inventory-template.csv"
    device.call("push", str(fixture), "/sdcard/Download/stock-release-fixture.csv")
    device.shell("am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
                 "-d", "file:///sdcard/Download/stock-release-fixture.csv")
    device.call("install", "-r", args.apk)
    device.shell("am", "start", "-W", "-S", "-f", "0x10008000",
                 "-n", PACKAGE + "/.MainActivity")
    device.find("Cycle count closed")
    device.tap("Safety light · Reconciled")
    device.find("AB · 10 · Needs recount")
    device.find("CD · 10 · Reconciled")
    device.tap("Back to cycle")
    print("Existing cycle and both audit rows preserved after upgrade.", file=sys.stderr)

    device.shell("cmd", "connectivity", "airplane-mode", "enable")
    try:
        device.tap("Import inventory CSV")
        device.tap("Show roots", "Open navigation drawer")
        device.tap("Downloads", resource="android:id/title")
        device.tap("stock-release-fixture.csv")
        device.find("Imported 2 stock items.")
        device.find("stock-release-fixture")
        device.tap("USB-C cable · Not counted")
        device.find("Expected quantity: 9")
        device.input("Observer initials", "AR")
        device.input("Observed quantity", "9")
        device.tap("Record count")
        device.find("USB-C cable · Reconciled")
        device.shell("am", "force-stop", PACKAGE)
        device.start()
        device.find("USB-C cable · Reconciled")
        device.find("Task lamp · Not counted")
        if args.evidence_image:
            args.evidence_image.write_bytes(device.call("exec-out", "screencap", "-p"))
        device.tap("Task lamp · Not counted")
        device.input("Observer initials", "AR")
        device.input("Observed quantity", "4")
        device.tap("Record count")
        device.find("Task lamp · Reconciled")
        device.tap("Close cycle")
        device.tap("Close cycle", "CLOSE CYCLE", kind="android.widget.Button")
        device.find("Cycle count closed")
        listing = "ls -1 /sdcard/Download 2>/dev/null || true"
        current_files = set(device.shell(listing).decode().splitlines())
        device.tap("Export CSV")
        device.tap("Save", "SAVE")
        device.find("Exported audit CSV.")
        created = set(device.shell(listing).decode().splitlines()) - current_files
        report = [name for name in created if name.startswith("stocksprint") and name.endswith(".csv")]
        assert len(report) == 1
        raw = device.shell("cat", shlex.quote("/sdcard/Download/" + report[0])).decode()
        rows = list(csv.DictReader(io.StringIO(raw)))
        assert [(item["sku"], int(item["observed"])) for item in rows] == [("CAB-11", 9), ("LMP-32", 4)]
        device.tap("Inventory cycles")
        device.tap("Sample inventory · Closed")
        device.find("Safety light · Reconciled")
        print(json.dumps({"prior_cycle_preserved":True,"prior_audit_rows_verified":2,
                          "imported_stock_items":2,"imported_count_survived_offline_restart":True,
                          "imported_export_rows":len(rows),"can_reopen_closed_cycle":True}, indent=2))
    finally:
        device.shell("cmd", "connectivity", "airplane-mode", "disable")


if __name__ == "__main__":
    main()
