"""Exercise the system file picker, replace/cancel, language and start on a test AVD.
The test input has no audio. Never invoke against a user's device.
"""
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
                if value not in (el.get("text") or '') and value not in (el.get('content-desc') or ''):continue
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

def capture(name):
    Path('screens').mkdir(exist_ok=True)
    Path('screens/'+name+'.png').write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=20))

def run():
    assert '1' in [adb('shell','getprop',s) for s in ('ro.kernel.qemu','ro.boot.qemu')]
    print('Emulator API',adb('shell','getprop','ro.build.version.sdk'))
    adb('shell','input','keyevent','82')
    adb('shell','settings','put','global','window_animation_scale','0')
    adb('shell','settings','put','global','transition_animation_scale','0')
    adb('shell','settings','put','global','animator_duration_scale','0')
    adb('push','Waves.01.mp4','/sdcard/Download/Waves.01.mp4')
    adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file:///sdcard/Download/Waves.01.mp4')
    print(adb('shell','am','start','-W','-n','app.hibiki/.MainActivity'))
    time.sleep(1)
    visible("选择视频")
    capture("start")
    visible("选择视频",True)
    try:visible("Waves.01",True)
    except AssertionError:
        adb("shell","input","keyevent","4")
        time.sleep(1)
        visible("选择视频",True)
        try:visible("Show roots",True,2)
        except AssertionError:visible("显示根目录",True,2)
        try:visible('Downloads',True,2)
        except AssertionError:visible("下载",True,2)
        visible("Waves.01",True)
    visible("Waves.01.srt")
    visible("生成字幕")
    visible("3 秒")
    visible("日语")
    capture("confirm")
    assert "app.hibiki/.Job" not in adb("shell","dumpsys","activity","services","app.hibiki")
    print("File preview and no service before confirmation OK",flush=True)
    visible("音轨语言",True)
    visible("英语",True)
    visible("英语")
    visible("更换",True)
    time.sleep(.8)
    adb("shell","input","keyevent","4")
    visible("Waves.01.srt")
    visible("英语")
    print("Language switch and cancel replacement OK",flush=True)
    visible("生成字幕",True)
    visible("未生成字幕",n=15)
    capture("handled-error")
    print("Explicit start and no-audio input handled",flush=True)
    assert 'FATAL EXCEPTION' not in adb('shell','logcat','-d','-b','crash')

try:run()
except Exception:
    capture("failure")
    print(adb('shell','logcat','-d','-b','crash')[-1400:])
    raise
