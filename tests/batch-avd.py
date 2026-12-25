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
        try:screen=ui()
        except Exception:continue
        labels=[e.get("text") for e in screen.iter("node") if e.get("text")]
        print(labels[:8],flush=True)
        if any(label in t for t in labels):return
        if '未生成字幕' in labels:break
        time.sleep(4)
    raise AssertionError(label)

assert '1' in [adb('shell','getprop',s) for s in ('ro.kernel.qemu','ro.boot.qemu')]
adb("shell","input","keyevent","82")
visible("2038 MB")
visible("手动导入",True)
visible("ASR-ja.zip")
visible("关闭",True)
visible("日语音轨",True)
visible("英语",True)
visible("1419 MB",True)
time.sleep(2)
wait_for("选择视频")
adb("shell","cmd","connectivity","airplane-mode","enable")
adb("shell","svc","wifi","disable")
adb("shell","svc","data","disable")
adb("shell","am","force-stop","app.hibiki")
adb("shell","am","start","-W","-n","app.hibiki/.MainActivity")
for group in ["One","Two"]:
    adb("shell","mkdir","-p","/sdcard/Movies/"+group)
    adb("push","jfk.wav","/sdcard/Movies/"+group+"/Voice.wav")

def tap(pattern,hold=False,optional=False):
    for attempt in range(2):
        nodes=list(ui().iter("node"))
        for el in nodes:
            if not re.fullmatch(pattern,el.get("text") or el.get("content-desc") or "",re.I):continue
            if not el.get("enabled")=="true":continue
            x,y,r,b=map(int,re.findall(r'\d+',el.get("bounds")))
            pos=[str((x+r)//2),str((y+b)//2)]
            adb("shell","input",*(["swipe"]+pos+pos+["950"] if hold else ["tap"]+pos))
            return True
        if optional:return False
        time.sleep(1)
    print([(el.get("text") or el.get("content-desc")) for el in nodes if el.get("text") or el.get("content-desc")])
    raise AssertionError(pattern)

def choose(group):
    tap("Show roots")
    nodes=list(ui().iter("node"))
    print([n.get("text") for n in nodes if n.get("text")])
    tap("sdk.*|Pixel.*|Internal storage|Android SDK.*|Android Emulator.*")
    tap("Movies")
    tap(group)
    tap("List view",optional=True)
    tap("Voice[.]wav")

def batch(first):
    visible("选择",True)
    choose("One")
    visible("继续添加视频",True)
    choose("Two")
    visible("共 2 个")
    if first:
        visible("并行数量",True)
        visible("同时 2 个",True)
    visible("批量生成字幕",True)
    if first:
        for group in ["One","Two"]:
            visible(group)
            tap("Use this folder")
            tap("Allow",optional=True)
    wait_for("队列结束",300)

batch(True)
visible("保存 2")
for group in ["One","Two"]:
    data=adb("exec-out","cat","/sdcard/Movies/"+group+"/Voice.srt")
    assert "-->" in data
    print(group,data[:110])
Path("edited.srt").write_text("modified")
adb("push","edited.srt","/sdcard/Movies/Two/Voice.srt")
adb("shell","am","force-stop","app.hibiki")
if Path("upgrade.apk").is_file():
    assert "versionCode=12 " in adb("shell","dumpsys","package","app.hibiki")
    assert "Success" in subprocess.check_output(["adb","install","-r","upgrade.apk"],timeout=120,text=True)
    assert "versionCode=13 " in adb("shell","dumpsys","package","app.hibiki")
    assert adb("shell","settings","get","global","airplane_mode_on")=="1"
    print("Same signature in-place upgrade verified")
adb("shell","am","start","-W","-n","app.hibiki/.MainActivity")
visible("选择视频")
visible("英语音轨")
batch(False)
visible("跳过 2",True)
visible("来源未确认")
visible("默认 Hy-MT3")
assert adb("exec-out","cat","/sdcard/Movies/Two/Voice.srt")=="modified"
print("Separate folders, same basename, retained grants, provenance and no overwrite OK")
