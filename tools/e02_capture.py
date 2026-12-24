"""Read-only, per-scene ADB snapshots. No log clearing or audio recording."""
import argparse
import datetime
import pathlib
import re
import subprocess
import time

PKG = "io.github.gcbond.openhc"
SCENES = ("base", "native", "bluetooth", "music440", "music442", "flat442", "nav442", "swipe")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("-s", "--serial", required=True)
    p.add_argument("scene", choices=SCENES)
    p.add_argument("--seconds", type=int, default=30, choices=range(10, 121), metavar="10-120")
    p.add_argument("--out", type=pathlib.Path, default=pathlib.Path.home() / "E02-data")
    a = p.parse_args()
    adb = ["adb", "-s", a.serial]
    if subprocess.check_output(adb + ["get-state"], timeout=8).strip() != b"device":
        p.error("ADB 未连接")
    dest = a.out / (datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f-") + a.scene)
    dest.mkdir(mode=0o700, parents=True)
    print(dest, flush=True)
    issues = []

    def snap(name, cmd):
        try:
            r = subprocess.run(adb + ["shell", cmd], capture_output=True, timeout=10)
            data = (r.stdout + r.stderr).decode(errors="replace")
            if r.returncode or not data.strip() or re.search("Permission Denial|Permission denied|Can't find service", data, re.I):
                issues.append(name)
        except subprocess.TimeoutExpired:
            data = "TIMEOUT"
            issues.append(name)
        (dest / (name + ".txt")).write_text(data)
        return data.strip()

    snap("device", "id; getenforce; getprop ro.product.model; getprop ro.board.platform; "
         "getprop ro.build.version.sdk; dumpsys package " + PKG + " | grep version")
    if a.scene == "base":
        snap("cpu", "cat /proc/cpuinfo /proc/meminfo /proc/loadavg; cat /dev/cpuset/*/cpus")
        snap("alsa", "cat /proc/asound/cards /proc/asound/pcm /proc/asound/devices")
        snap("config", "for d in /vendor/etc /system/etc; do for name in audio_policy_configuration.xml "
             "audio_policy.conf audio_effects.xml audio_effects.conf mixer_paths.xml; do f=$d/$name; "
             'if [ -r "$f" ]; then echo "$f"; cat "$f"; fi; done; done')
        snap("display", "wm size; dumpsys SurfaceFlinger --latency | head -1")
    else:
        start = snap("start", "date '+%m-%d %H:%M:%S.000'").splitlines()[-1:]
        if not start or not re.fullmatch(r"\d\d-\d\d \d\d:\d\d:\d\d\.000", start[0]):
            raise SystemExit("无法获取车机时间，已停止本轮")
        pid = snap("pid", "pidof " + PKG).split()
        print("开始采集，请保持当前场景", flush=True)
        end = time.monotonic() + a.seconds
        snap("flinger-before", "dumpsys media.audio_flinger")
        snap("policy", "dumpsys media.audio_policy")
        snap("audio", "dumpsys audio")
        if pid and pid[0].isdigit():
            snap("threads", f"cat /proc/{pid[0]}/cgroup; top -H -b -n 1 -p {pid[0]}")
        if a.scene in ("swipe", "nav442"):
            snap("codec", "dumpsys media.codec")
            snap("layers", "dumpsys SurfaceFlinger --list")
        time.sleep(max(0, end - time.monotonic()))
        snap("flinger-after", "dumpsys media.audio_flinger")
        if a.scene not in ("native", "bluetooth"):
            tags = " ".join("OpenHC-" + t + ":I" for t in ("PCM", "Audio", "AudioFocus", "Touch", "Video", "VideoDecoder", "Diag"))
            logs = snap("logs", f"logcat -d -v threadtime -T '{start[0]}' {tags} '*:S'")
            rows = [line for line in logs.splitlines() if "OpenHC-PCM" in line and "rmsDbFS=" in line]
            (dest / "pcm.txt").write_text("\n".join(rows))
            print("PCM 统计窗口数", len(rows))
            if a.scene.endswith("442") and not rows:
                issues.append("无 PCM 窗口，请检查版本、日志权限和播放格式")
    print("需复核", issues)
    (dest / "issues.txt").write_text("\n".join(issues))


if __name__ == "__main__":
    main()
