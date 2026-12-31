"""Measure using the app's first-frame callback in Diagnostics on a disposable TV.
Run from the root of KinoTV on a fresh test AVD. This resets only the test app.
"""
from pathlib import Path
import os, sys, time
from timing import adb, key, measure, unified, select_card

def shot(path):
    path.write_bytes(adb('exec-out','screencap','-p'))

def trial(folder,provider,dwell):
    hd=provider=='hd'
    label=provider+'-'+str(dwell)
    if not os.environ.get('ANDROID_SERIAL','').startswith('emulator-'):
        raise RuntimeError('Test AVD required')
    if adb('shell','pm','clear','tv.kino.app').strip()!=b'Success':
        raise RuntimeError('Test app reset failed')
    time.sleep(.8)
    measure(lambda:adb('shell','am','start','-n','tv.kino.app/.MainActivity'),True)
    select_card()
    if hd:key(22)
    time.sleep(.5)
    measure(lambda:key(23))
    if hd:key(22)
    time.sleep(dwell)
    key(23)
    time.sleep(8)
    # First Back closes playback, second returns from the catalog to home.
    key(4)
    time.sleep(.55)
    measure(lambda:key(4),True)
    time.sleep(.3)
    if unified():key(19)
    adb('shell','input','keyevent','19','22','23')
    time.sleep(.35)
    adb('shell','input','keyevent','22','23')
    time.sleep(.65)
    shot(folder/(label+'.png'))
    print(label,'diagnostics captured',flush=True)

if __name__=='__main__':
    folder=Path(sys.argv[1])
    folder.mkdir(exist_ok=True,parents=True)
    for spec in sys.argv[2:]:
        provider,dwell=spec.split(':')
        trial(folder,provider,float(dwell))
