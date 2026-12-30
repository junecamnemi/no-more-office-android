import subprocess as sp,os,sys,concurrent.futures as cf,hashlib,time
from pathlib import Path
from fetch import fetch,release,folder
os.environ.update(GIT_TERMINAL_PROMPT='0',GIT_LFS_SKIP_SMUDGE='1',GIT_CONFIG_NOSYSTEM='1',GIT_CONFIG_GLOBAL='NUL',HOME=str(Path('home').resolve()))
root=Path('eo')
def git(*args,wd='.'):
    return sp.check_output(['git','-c','core.longpaths=true','-c','core.autocrlf=false','-c','http.version=HTTP/1.1',*args],cwd=wd,encoding='utf8').strip()
def arm():
    a=next(i for i in release['assets'] if 'arm64' in i['name'])
    p=fetch(a['browser_download_url'],a['name'])
    assert hashlib.file_digest(p.open('rb'),'sha256').hexdigest() in (folder/'SHA256SUMS').read_text(encoding='utf8')
def record(d):
    url=git('remote','get-url','origin',wd=d)
    sha=git('rev-parse','HEAD',wd=d)
    print(d,sha,flush=True)
    for p in Path(git('rev-parse','--absolute-git-dir',wd=d),'objects','pack').glob('*.pack'):
        row=f'{p.relative_to(Path.cwd())}\t{p.stat().st_size}\t{hashlib.file_digest(p.open("rb"),"sha256").hexdigest()}\t{url}#{sha}'
        with (folder/'git.tsv').open('a',encoding='utf8') as f:print(row,file=f)
def module(m):
    commit=git('rev-parse','HEAD:'+m,wd=root)
    d=root/m
    if not (d/'.git').exists():
        git('init','-q',wd=d)
        git('remote','add','origin',git('config','submodule.'+m+'.url',wd=root),wd=d)
    if not (d/'.git/refs/heads/pinned').is_file():
        git('fetch','--depth=1','--no-tags','origin',commit,wd=d)
        git('checkout','-q','-b','pinned',commit,wd=d)
    assert git('rev-parse','HEAD',wd=d)==commit
    record(d)
with cf.ThreadPoolExecutor(6) as pool:
    tasks=[pool.submit(arm)]
    if not (root/'.git').exists():
        git('clone','--depth','1','--branch','v0.1.0-alpha.1','https://github.com/Euro-Office/MobileEditors.git','eo')
    record(root)
    mods='documents-app-android editors-android editors-engine sdkjs core'.split()
    git('submodule','init',*mods,wd=root)
    tasks.extend(pool.submit(module,m) for m in mods)
    for t in cf.as_completed(tasks):
        if t.exception():print(t.exception(),flush=True)

