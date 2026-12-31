"""Measure visible UI with ADB on the 1280x720 TV emulator, including ADB overhead."""
import subprocess, time, struct, sys
def adb(*args): return subprocess.check_output(['adb',*args])
def key(code): adb('shell','input','keyevent',str(code))
def unified():
    import re
    version=re.search(rb'\bversionCode=(\d+)',adb('shell','dumpsys','package','tv.kino.app'))
    return version is not None and int(version[1])>=9
def select_card():
    if unified():key(20)
def measure(action,home=False):
    start=time.monotonic()
    action()
    while time.monotonic()-start<45:
        frame=adb('exec-out','screencap')
        assert struct.unpack_from('<II',frame)==(1280,720)
        def rgb(x,y):
            offset=len(frame)-1280*720*4+4*(y*1280+x)
            return tuple(frame[offset:offset+3])
        if home:
            r,g,b=rgb(204,319)
            old=r>155 and r>b+45 and rgb(823,322)[2]>90
            r,g,b=rgb(204,410)
            ok=old or (r>180 and r>b+55 and rgb(454,421)[2]>130
                       and rgb(780,400)[0]>140 and rgb(1034,410)[1]>160)
        else:
            colors=[rgb(x,360) for x in range(110,280,7)]
            ok=(max(c[0] for c in colors)-min(c[0] for c in colors)>55
                and rgb(312,137)[0]>30 and max(rgb(111,180))<120
                and rgb(453,149)[2]>35)
        if ok:return round(time.monotonic()-start,3)
        time.sleep(.045)
    raise RuntimeError('Screen not detected')
if __name__=='__main__':
    adb('shell','am','force-stop','tv.kino.app')
    time.sleep(1.5)
    print('Launch',measure(lambda:adb('shell','am','start','-n','tv.kino.app/.MainActivity'),True),flush=True)
    hd='--hd' in sys.argv
    select_card()
    if hd:key(22)
    time.sleep(.6)
    for i in range(3):
        print('HDRezka' if hd else 'LordFilm',i+1,measure(lambda:key(23)),flush=True)
        time.sleep(.5)
        measure(lambda:key(4),True)
        time.sleep(.4)
