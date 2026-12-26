"""Fresh English API 35 test emulator only. Provide jfk.wav in the working directory."""
import time, re, subprocess, xml.etree.ElementTree as ET
from pathlib import Path

def adb(*a):
    return subprocess.check_output(["adb",*a],timeout=20).decode(errors="replace").strip()

def ui():
    adb("shell","uiautomator","dump","/sdcard/review.xml")
    return ET.fromstring(adb("exec-out","cat","/sdcard/review.xml"))

def visible(value,tap=False,n=5):
    for _ in range(n):
        try:
            screen=ui()
            for el in screen.iter("node"):
                if value=="Waves.01":
                    if value not in (el.get("text") or ''):continue
                elif value not in (el.get("text") or '') and value not in (el.get('content-desc') or ''):continue
                if tap:
                    x,y,r,b=map(int,re.findall(r'\d+',el.get('bounds')))
                    adb("shell","input","tap",str((x+r)//2),str((y+b)//2))
                return
        except (ET.ParseError,subprocess.SubprocessError):pass
        time.sleep(.5)
    try:
        print([e.get('text') or e.get('content-desc') for e in ui().iter('node') if e.get('text') or e.get('content-desc')][:32])
    except Exception:pass
    print(adb('shell','dumpsys','window','windows').split('mCurrentFocus=')[-1][:125])
    raise AssertionError('UI text missing: '+value)


def wait_for(label,limit=480):
    end=time.monotonic()+limit
    while time.monotonic()<end:
        labels=[e.get("text") for e in ui().iter("node") if e.get("text")]
        print(labels[:8],flush=True)
        if any(label in t for t in labels):return
        if '未生成字幕' in labels or any('一键下载' in t for t in labels):break
        time.sleep(4)
    raise AssertionError(label)

assert '1' in [adb('shell','getprop',s) for s in ('ro.kernel.qemu','ro.boot.qemu')]
adb("shell","input","keyevent","82")
visible("690 MB")
visible("自动识别",True)
visible("英语视频 → 英语原文",True)
visible("71 MB",True)
adb("shell","input","keyevent","3")
adb("shell","input","keyevent","223")
time.sleep(1)
services=adb("shell","dumpsys","activity","services","app.hibiki")
print(services[:1200])
assert "DownloadService" in services and "isForeground=true" in services
time.sleep(18)
adb("shell","input","keyevent","224")
adb("shell","wm","dismiss-keyguard")
adb("shell","am","start","-W","-n","app.hibiki/.MainActivity")
wait_for("选择视频",180)
visible("英语视频",True)
visible("英语视频 → 中文字幕",True)
visible("1349 MB",True)
wait_for("MB/s",100)
visible("暂停下载",True)
visible("继续下载")
adb("shell","am","force-stop","app.hibiki")
adb("shell","am","start","-W","-n","app.hibiki/.MainActivity")
visible("继续下载",True)
wait_for("MB/s",100)
visible("暂停下载",True)
visible("继续下载")
log=adb("logcat","-d","-s","Hibiki:I")
assert re.search("HTTP 206 resume offset=[1-9]",log),log[-500:]
print("Range resume OK")
visible("英语视频",True)
visible("自动识别 · 日语 / 英语",True)
adb("shell","cmd","connectivity","airplane-mode","enable")
adb("shell","svc","wifi","disable")
adb("shell","svc","data","disable")
adb("push","jfk.wav","/sdcard/Music/jfk.wav")
adb("shell","am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d","file:///sdcard/Music/jfk.wav")
time.sleep(3)
records=adb("shell","content","query","--uri","content://media/external/audio/media","--projection","_id:_display_name")
row=re.search(r"_id=(\d+), _display_name=jfk.wav",records)
assert row,records[:300]
uri="content://media/external/audio/media/"+row[1]
print(adb("shell","am","start","-W","-a","android.intent.action.SEND","-n","app.hibiki/.MainActivity","-t","audio/wav","-d",uri,"--eu","android.intent.extra.STREAM",uri,"--grant-read-uri-permission"))
visible("jfk.srt")
visible("开始识别",True)
visible("USE THIS FOLDER",True)
for _ in range(5):
    matches=[e for e in ui().iter("node") if e.get("text","").lower()=="allow"]
    if matches:
        visible(matches[0].get("text"),True)
        break
    time.sleep(.4)
time.sleep(1)
adb("shell","input","keyevent","3")
time.sleep(18)
adb("shell","am","start","-W","-n","app.hibiki/.MainActivity")
wait_for("字幕已保存",80)
assert "-->" in adb("shell","cat","/sdcard/Music/jfk.srt")
visible("×")
print("Offline subtitle generation OK")
assert not adb("shell","find /sdcard/Download -name jfk.srt")
adb("shell","am","force-stop","app.hibiki")
print(adb("shell","am","start","-W","-a","android.intent.action.SEND","-n","app.hibiki/.MainActivity","-t","audio/wav","-d",uri,"--eu","android.intent.extra.STREAM",uri,"--grant-read-uri-permission"))
visible("jfk.srt")
visible("开始识别",True)
wait_for("已有字幕",30)
print("Cold start: reused folder and skipped duplicate without another grant")
