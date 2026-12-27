"""Linux host only. Sample anonymous and file-backed RSS, get peak using wait4."""
import os, pathlib, subprocess, sys, time

process = subprocess.Popen(sys.argv[1:])
status = pathlib.Path('/proc') / str(process.pid) / 'status'
peak = dict(RssAnon=0, RssFile=0, VmRSS=0)
while True:
    try:
        for line in status.read_text().splitlines():
            key, _, rest = line.partition(':')
            if key in peak:
                peak[key] = max(peak[key], int(rest.split()[0]))
    except (FileNotFoundError, ProcessLookupError):
        pass
    pid, rc, usage = os.wait4(process.pid, os.WNOHANG)
    if pid:
        process.returncode = os.waitstatus_to_exitcode(rc)
        print("peak KiB", usage.ru_maxrss, "sampled maxima KiB", peak,
              "CPU seconds", round(usage.ru_utime+usage.ru_stime, 3))
        sys.exit(process.returncode)
    time.sleep(0.05)
