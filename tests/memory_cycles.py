"""Screen transitions and resource counts on a disposable, unmetered TV AVD.
Leave the default source and the first movie unchanged. Does not clear app data.
"""
import csv, os, re, sys, time
from timing import adb, key, measure, select_card

def snapshot(label):
    info=adb('shell','dumpsys','meminfo','tv.kino.app').decode()
    def field(name):
        return int(re.search(r'(?m)^.*?\b'+name+r':\s+(\d+)',info).group(1))
    pid=adb('shell','pidof','tv.kino.app').decode().strip()
    threads=adb('shell','ps','-T','-p',pid).decode()
    return [label,pid,field('TOTAL PSS'),field('Java Heap'),field('Native Heap'),
            field('Activities'),field('WebViews'),field('Views'),threads.count('ExoPlayer:Play')]

if __name__=='__main__':
    if not os.environ.get('ANDROID_SERIAL','').startswith('emulator-'):
        raise RuntimeError('Test AVD required')
    n=int(sys.argv[1]) if len(sys.argv)>1 else 8
    adb('shell','am','force-stop','tv.kino.app')
    measure(lambda:adb('shell','am','start','-n','tv.kino.app/.MainActivity'),True)
    select_card()
    measure(lambda:key(23))
    writer=csv.writer(sys.stdout)
    writer.writerow(['state','pid','pss_kib','java_kib','native_kib','activities','webviews','views','players'])
    time.sleep(4)
    first=snapshot('before')
    writer.writerow(first)
    for i in range(1,n+1):
        key(23)
        time.sleep(4 if i==1 else 2.8)
        active=snapshot('play-'+str(i))
        writer.writerow(active)
        if active[1]!=first[1] or active[7]<12 or active[8]!=1:
            raise RuntimeError('Expected exactly one open player in the same process')
        measure(lambda:key(4))
        time.sleep(.8)
        returned=snapshot('back-'+str(i))
        writer.writerow(returned)
        if returned[1]!=first[1] or returned[8]>1 or returned[7]>=active[7]:
            raise RuntimeError('Player views or playback threads remain after Back')
        sys.stdout.flush()
    # Move off the poster to avoid another automatic preparation.
    key(19)
    time.sleep(28)
    end=snapshot('idle')
    writer.writerow(end)
    if end[1]!=first[1] or end[5:7]!=[1,1] or end[8]:
        raise RuntimeError('Unexpected process, Activity, WebView or playback thread count')
