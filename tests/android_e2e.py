"""Exercise the Android app with a disposable ADB emulator and fictional counts."""
import argparse
import csv
import io
import json
from pathlib import Path
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGE = "dev.beaprogram.stocksprint"


class Device:
    def __init__(self, adb, serial):
        if not re.fullmatch(r"emulator-\d+", serial):
            raise ValueError("Use a disposable emulator.")
        self.adb = [adb, "-s", serial]

    def call(self, *args):
        return subprocess.check_output([*self.adb, *args], stderr=subprocess.STDOUT, timeout=70)

    def shell(self, *args):
        return self.call("shell", *args)

    def find(self, *labels, kind=None, resource=None):
        visible = set()
        end = time.monotonic() + 55
        while time.monotonic() < end:
            raw = self.shell("rm -f /sdcard/stocksprint-ui.xml; uiautomator dump /sdcard/stocksprint-ui.xml >/dev/null; cat /sdcard/stocksprint-ui.xml 2>/dev/null || true")
            start = raw.find(b"<?xml")
            if start < 0:
                continue
            for node in ET.fromstring(raw[start:]).iter("node"):
                values = (node.get("text"), node.get("content-desc"))
                visible.update(value for value in values if value)
                if any(value in labels for value in values) and (kind is None or node.get("class") == kind) and (resource is None or node.get("resource-id") == resource):
                    return node
        raise AssertionError(f"Could not find {labels}; visible labels: {sorted(visible)}")

    def tap(self, *labels, kind=None, resource=None):
        left, top, right, bottom = map(int, re.findall(r"\d+", self.find(*labels, kind=kind, resource=resource).get("bounds")))
        self.shell("input", "tap", str((left+right)//2), str((top+bottom)//2))

    def input(self, label, text):
        self.tap(label, kind="android.widget.EditText")
        self.shell("input", "text", text)
        self.shell("input", "keyevent", "4")

    def start(self):
        self.shell("am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
        self.find("Cycle count", "Cycle count closed")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", required=True)
    parser.add_argument("--screenshot", type=Path)
    args = parser.parse_args()
    d = Device(args.adb, args.serial)
    d.call("install", "-r", args.apk)
    d.shell("pm", "clear", PACKAGE)  # Only the synthetic app on this disposable emulator.
    d.shell("cmd", "connectivity", "airplane-mode", "enable")
    assert d.shell("settings", "get", "global", "airplane_mode_on").strip() == b"1"

    def form(actor, count):
        d.input("Observer initials", actor)
        d.input("Observed quantity", str(count))
        d.tap("Record count")

    try:
        d.start()
        d.tap("Safety light · Not counted")
        form("AB", 10)
        d.find("Safety light · Needs recount")
        d.shell("am", "force-stop", PACKAGE)
        d.start()
        d.tap("Safety light · Needs recount")
        d.find("AB · 10 · Needs recount")
        form("AB", 10)
        d.find("A different observer must recount this item.")
        d.shell("input", "keyevent", "4")
        d.start()
        d.tap("Safety light · Needs recount")
        form("CD", 10)
        d.find("Safety light · Reconciled")

        for label, expected in [("Locker key", 8), ("Storage bin", 5)]:
            d.tap(label + " · Not counted")
            form("AB", expected)
            d.find(label + " · Reconciled")

        d.tap("Close cycle")
        d.tap("Close cycle", "CLOSE CYCLE", kind="android.widget.Button")
        d.find("Cycle count closed")
        if args.screenshot:
            args.screenshot.write_bytes(d.call("exec-out", "screencap", "-p"))

        previous = set(d.shell("ls -1 /sdcard/Download 2>/dev/null || true").decode().splitlines())
        d.tap("Export CSV")
        d.tap("Save", "SAVE")
        d.find("Exported audit CSV.")
        exported = set(d.shell("ls -1 /sdcard/Download").decode().splitlines()) - previous
        reports = [name for name in exported if name.startswith("stocksprint") and name.endswith(".csv")]
        assert len(reports) == 1, f"Expected one new report in Downloads, found {reports}"
        content = d.shell("cat", shlex.quote("/sdcard/Download/" + reports[0])).decode()
        rows = list(csv.DictReader(io.StringIO(content)))
        assert len(rows) == 4
        assert [(r["observer"], r["decision"]) for r in rows if r["sku"] == "EL-104"] == [
            ("AB", "Needs recount"), ("CD", "Reconciled")]
        assert sum(int(r["variance"]) != 0 for r in rows) == 2
        print(json.dumps({"android_api": d.shell("getprop", "ro.build.version.sdk").decode().strip(),
                          "offline_restart": True, "same_observer_rejected": True, "closed": True,
                          "exported_rows": len(rows), "reconciled_skus": 3}, indent=2))
    finally:
        d.shell("cmd", "connectivity", "airplane-mode", "disable")


if __name__ == "__main__":
    main()
