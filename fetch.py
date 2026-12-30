import hashlib, json, sys, urllib.request
from pathlib import Path
base='https://api.github.com/repos/Euro-Office/MobileEditors/releases/tags/v0.1.0-alpha.1'
folder=Path("downloads")
def fetch(url,name):
    p=folder/name
    if not p.exists():
        req=urllib.request.Request(url,headers={'User-Agent':'NMO-android-trial'})
        with urllib.request.urlopen(req,timeout=90) as r, p.with_suffix('.part').open('wb') as out:
            while data:=r.read(1024*1024): out.write(data)
        p.with_suffix('.part').replace(p)
    sha=hashlib.file_digest(p.open('rb'),'sha256').hexdigest()
    record=f'{p.name}\t{p.stat().st_size}\t{sha}\t{url}'
    print(record,flush=True)
    log=folder/'sources.tsv'
    with log.open('a',encoding='utf8') as f:
        if record not in log.read_text(encoding='utf8'): print(record,file=f)
    return p
release=json.loads(fetch(base,'release.json').read_text(encoding='utf8'))
for a in release['assets']:
    print(a['name'],a['size'])
    if 'SHA256SUMS'==a['name'] or ('apk' in sys.argv and a['name'].endswith('.apk') and 'x86_64' in a['name']):
        path=fetch(a['browser_download_url'],a['name'])
        if path.suffix=='.apk': assert hashlib.file_digest(path.open('rb'),'sha256').hexdigest() in (folder/'SHA256SUMS').read_text(encoding='utf8')
if 'src' in sys.argv:
    fetch('https://codeload.github.com/Euro-Office/MobileEditors/zip/refs/tags/v0.1.0-alpha.1','MobileEditors.zip')
    fetch('https://raw.githubusercontent.com/Euro-Office/core/master/Readme.md','core-readme.md')
