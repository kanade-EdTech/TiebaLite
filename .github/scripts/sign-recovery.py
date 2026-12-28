"""B04 on a disposable Android emulator with the opt-in recovery APK installed.

This test changes networking, terminates only the isolated fixture's process and
reboots that emulator. It never starts the normal Tieba Lite application.
"""
import argparse
import re
import subprocess
import time

PACKAGE = "com.huanchengfly.tieba.post.recovery"
ACTIVITY = "com.huanchengfly.tieba.post.activities.OKSignActivity"


def wait_for(message, condition, seconds=120):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if condition():
            print(message, flush=True)
            return
        time.sleep(2)
    raise RuntimeError("Timeout waiting for " + message)


def check_events(lines):
    operations = [line for line in lines if line.startswith(("LIST ", "WRITE ", "TIMEOUT "))]
    expected = ["LIST 0", "WRITE 1", "LIST 1", "WRITE 2", "LIST 2", "WRITE 3"]
    if operations != expected:
        raise RuntimeError(f"Unexpected order or duplicate request: {operations}")
    for index in (1, 2):
        between = lines[lines.index(f"WRITE {index}") + 1:lines.index(f"LIST {index}")]
        if not any(line.startswith("PROCESS ") for line in between):
            raise RuntimeError(f"No process restart after write {index}")
    final = [line for line in lines if line.startswith("STATE ")]
    if not final or final[-1] != "STATE COMPLETE ALREADY,ALREADY,SIGNED,ALREADY":
        raise RuntimeError("Incorrect result at completion")


def exercise(args):
    command = [args.adb, "-P", str(args.port), "-s", args.serial]

    def adb(*params, optional=False):
        result = subprocess.run(command + list(params), capture_output=True, text=True,
                                encoding="utf-8", errors="replace", timeout=35)
        if result.returncode and not optional:
            raise RuntimeError(f"ADB operation failed: {params} {result.stderr.strip()}")
        return result.stdout.strip() if not result.returncode else ""

    def guard():
        if not re.fullmatch("emulator-[0-9]+", args.serial) or adb("emu", "avd", "name").splitlines()[0] != args.avd:
            raise RuntimeError("Use the explicitly named disposable emulator")
        if adb("shell", "getprop", "ro.hardware") not in ("ranchu", "goldfish"):
            raise RuntimeError("Expected Android emulator")
        if not adb("shell", "pm", "path", PACKAGE):
            raise RuntimeError("Install the separate recovery APK first")

    def journal():
        return adb("shell", "run-as", PACKAGE, "cat", "files/recovery-events", optional=True).splitlines()

    def network(enabled):
        for service in ("wifi", "data"):
            adb("shell", "svc", service, "enable" if enabled else "disable")

        def ready():
            match = re.search(r"Active default network:\s*(\S+)", adb("shell", "dumpsys", "connectivity"), re.I)
            return match and (match.group(1).lower() != "none") == enabled

        wait_for("Connected" if enabled else "Disconnected", ready, 45)

    def interrupt_first_write():
        adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        adb("shell", "wm", "dismiss-keyguard")
        if int(adb("shell", "getprop", "ro.build.version.sdk")) >= 33:
            adb("shell", "pm", "revoke", PACKAGE, "android.permission.POST_NOTIFICATIONS")
            adb("shell", "pm", "set-permission-flags", PACKAGE, "android.permission.POST_NOTIFICATIONS", "user-set")
        network(False)
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}")
        adb("shell", "input", "keyevent", "KEYCODE_HOME")
        wait_for("Waiting offline", lambda: any(row.startswith("STATE WAITING") for row in journal()), 60)
        if any(row.startswith(("LIST ", "WRITE ")) for row in journal()):
            raise RuntimeError("Unexpected traffic offline")
        network(True)
        wait_for("First write accepted", lambda: "WRITE 1" in journal(), 300)
        pid = adb("shell", "pidof", PACKAGE)
        if not pid.isdecimal() or f"PROCESS {pid}" not in journal():
            raise RuntimeError("Unrecognized fixture PID")
        network(False)
        wait_for("Initial process gone", lambda: f"INTERRUPT {pid}" in journal() and
                 adb("shell", "pidof", PACKAGE, optional=True) != pid, 30)
        time.sleep(5)
        if "WRITE 2" in journal():
            raise RuntimeError("Second item sent before reconnect")
        network(True)
        return pid

    guard()
    previous = journal()
    if args.resume:
        interrupts = [line.split()[-1] for line in previous if line.startswith("INTERRUPT ")]
        if len(interrupts) != 1 or "WRITE 3" in previous or "TIMEOUT 2" in previous:
            raise RuntimeError("Expected an interrupted first write and a pending reboot")
    elif any(row.startswith(("LIST ", "WRITE ")) for row in previous):
        raise RuntimeError("Use a fresh harness or an upgraded, unsent offline batch")
    try:
        pid = interrupts[0] if args.resume else interrupt_first_write()
        wait_for("Second write accepted after process death", lambda: "WRITE 2" in journal(), 600)
        if adb("shell", "pidof", PACKAGE) == pid:
            raise RuntimeError("Process did not change")

        guard()
        ident = "/proc/sys/kernel/random/boot_id"
        before = adb("shell", "cat", ident)
        adb("reboot")

        def new_boot():
            current = adb("shell", "cat", ident, optional=True)
            return current and current != before and adb("shell", "getprop", "sys.boot_completed", optional=True) == "1"

        wait_for("Reboot verified", new_boot, 320)
        guard()
        adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        adb("shell", "wm", "dismiss-keyguard")
        wait_for("Completed in background after reboot",
                 lambda: any(row.startswith("STATE COMPLETE") for row in journal()), 600)
        time.sleep(5)
        check_events(journal())
    finally:
        if adb("get-state", optional=True) == "device":
            guard()
            print("\n".join(journal()), flush=True)
            network(True)
    print("PASS: three distinct writes, two reconciliations, one previously signed forum")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--port", type=int, default=5037)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--resume", action="store_true", help="Resume watching after a host timeout at write 2")
    parser.add_argument("--avd", required=True, help="Name of the disposable AVD to reboot")
    exercise(parser.parse_args())
