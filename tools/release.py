"""Generate release.json locally from an APK and its final HTTPS address."""
import argparse, hashlib, json, pathlib, re, subprocess, urllib.parse
args = argparse.ArgumentParser()
args.add_argument('apk',type=pathlib.Path)
args.add_argument('url')
args.add_argument('changes')
args.add_argument('--aapt',default='aapt')
a=args.parse_args()
u=urllib.parse.urlsplit(a.url)
if u.scheme!='https' or not u.hostname or u.username is not None:
    args.error('Укажите HTTPS-адрес APK')
info=subprocess.check_output([a.aapt,'dump','badging',str(a.apk)],text=True)
m=re.search(r"package: name='tv.kino.app' versionCode='(\d+)' versionName='([^']+)'",info)
if not m:
    args.error('Неверный пакет')
print(json.dumps(dict(versionCode=int(m[1]),versionName=m[2],apk=a.url,
    sha256=hashlib.sha256(a.apk.read_bytes()).hexdigest(),changes=a.changes),ensure_ascii=False,indent=2))
