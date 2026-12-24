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
    adb('shell','settings','put','secure','immersive_mode_confirmations','confirmed')
    print(adb('shell','am','start','-W','-n','app.hibiki/.MainActivity'))
    time.sleep(1)
    visible("选择视频")
    capture("start")
    # In grid mode a tap on the icon opens the video viewer. Use the text row.
    picker=False
    try:
        visible("选择视频",True)
        visible("Show roots",True,3)
        visible('Downloads',True,3)
        try:visible('List view',True,2)
        except AssertionError:pass
        visible("Waves.01",True)
        visible("Waves.01.srt",n=3)
        capture("picker")
        picker=True
        print("Picker confirmed",flush=True)
    except AssertionError:
        print("System picker was not verified",flush=True)
        capture("picker-failure")
    # Exercise the share path separately on this disposable test device.
    adb("shell","am","force-stop","app.hibiki")
    media=adb("shell","content","query","--uri","content://media/external/video/media","--projection","_id:_display_name")
    row=re.search(r"_id=(\d+), _display_name=Waves\.01\.mp4",media)
    if row is None:
        print(media[:430])
        assert picker,"No media URI"
        print("Share fixture unavailable",flush=True)
        raise AssertionError("Missing scanned test file")
    uri="content://media/external/video/media/"+row[1]
    print(adb("shell","am","start","-W","-a","android.intent.action.SEND","-n","app.hibiki/.MainActivity",
              "-t","video/mp4","-d",uri,"--eu","android.intent.extra.STREAM",uri,"--grant-read-uri-permission"))
    visible("Waves.01.srt")
    capture("confirm")
    print("Share confirmed",flush=True)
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
    if "versionName=1.1.1" in adb("shell","dumpsys","package","app.hibiki"):
        visible("未生成字幕",n=15)
        capture("handled-error")
    else:
        visible("ASR-en.zip")
        visible("Hy-MT3.gguf")
        assert "app.hibiki/.Job" not in adb("shell","dumpsys","activity","services","app.hibiki")
        capture("missing-models")
    assert 'FATAL EXCEPTION' not in adb('shell','logcat','-d','-b','crash')
    assert picker,"System picker was not verified"

try:run()
except Exception:
    capture("failure")
    print(adb('shell','logcat','-d','-b','crash')[-1400:])
    raise
