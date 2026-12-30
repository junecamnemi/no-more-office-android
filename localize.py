import json, re
from pathlib import Path
from xml.etree import ElementTree as E
from xml.sax.saxutils import escape
src=Path('eo/editors-android/libresources/src/main/res/values/strings.xml')
m={}
def key(t):return t.strip().casefold().replace("…","...").replace("\\'","'")
for p in Path("D:/Hermes/nmc/dist/NMO/editors/web-apps/apps").glob("*/main/locale/en.json"):
    ko=p.with_name("ko.json")
    if ko.exists():
        d=json.loads(ko.read_text(encoding='utf-8-sig'))
        for k,v in json.loads(p.read_text(encoding='utf-8-sig')).items():
            if isinstance(v,str) and isinstance(d.get(k),str) and re.search('[가-힣]',d[k]) and not re.search(r"[%<>\\'\"{}]",d[k]+v):
                m[key(v)]=d[k]
if Path('shared/ko.tsv').exists():
    for line in Path('shared/ko.tsv').read_text(encoding='utf8').splitlines():
        for pair in line.split('|'):
            if '=' in pair:
                a,b=pair.split('=',1);m[key(a.replace('FORMULAMARK','=formula'))]=b
out=[];missing=[]
for e in E.parse(src).getroot().findall("string"):
    a=e.get("name");v=e.text or ''
    if e.get('translatable')=='false':continue
    if key(v) in m:
        t=m[key(v)]
        assert sorted(re.findall(r'%\d\$[sd]',v))==sorted(re.findall(r'%\d\$[sd]',t)),(v,t)
        out.append(f'    <string name="{a}">{escape(t)}</string>')
    else:missing.append(v)
path=Path('android/src/main/res/values/ko.xml')
path.parent.mkdir(exist_ok=True,parents=True)
path.write_text('<resources>\n'+'\n'.join(out)+'\n</resources>',encoding='utf8')
Path('tmp/missing.txt').write_text('\n'.join(dict.fromkeys(missing)),encoding='utf8')
import shutil
res=Path('android/generated/resources')
shutil.copytree(src.parent.parent,res,dirs_exist_ok=True,ignore=shutil.ignore_patterns('values-*'))
tree=E.parse(src)
for e in list(tree.getroot()):
    if e.tag=='string' and key(e.text or '') in m and e.get('translatable')!='false': tree.getroot().remove(e)
tree.write(res/'values/strings.xml',encoding='utf8',xml_declaration=True)
print(len(out),len(missing))

