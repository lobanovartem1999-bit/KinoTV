"""Measure OK to first visible non-black scene on the same first LordFilm title.
Run on the source chooser, 1280x720. Exclude central spinner and bottom controls.
"""
import time, struct
from timing import adb, key, measure, select_card
def frame_pixels():
    frame=adb('exec-out','screencap')
    assert struct.unpack_from('<II',frame)==(1280,720)
    pixels=memoryview(frame)[-1280*720*4:]
    return [max(pixels[n:n+3]) for y in range(140,420,14) for x in range(128,1152,20)
            if x<555 or x>725 for n in [4*(y*1280+x)]]
select_card()
for trial in range(2):
    measure(lambda:key(23))
    time.sleep(1)
    start=time.monotonic()
    key(23)
    black=False
    while time.monotonic()-start<25:
        pix=frame_pixels()
        if sum(v<10 for v in pix)>len(pix)*.9:black=True
        if black and sum(v>65 for v in pix)>30:
            print('Scene',trial+1,round(time.monotonic()-start,3),flush=True)
            break
        time.sleep(.045)
    else: raise RuntimeError('No scene detected')
    key(4)
    time.sleep(.5)
    measure(lambda:key(4),True)
    time.sleep(.4)
