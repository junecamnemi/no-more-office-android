from pathlib import Path
import re,zipfile,hashlib,shutil
def write(p,s):
    p.parent.mkdir(exist_ok=True,parents=True)
    if not p.exists() or p.read_text(encoding='utf8')!=s:p.write_text(s,encoding='utf8')
gen=Path('android/generated')
for line in Path('downloads/SHA256SUMS').read_text(encoding='utf8').splitlines():
    digest,name=line.split()
    path=Path('downloads',name)
    with path.open('rb') as f:assert hashlib.file_digest(f,'sha256').hexdigest()==digest
    with zipfile.ZipFile(path) as z:
        for i in z.infolist():
            if i.is_dir():continue
            n=i.filename
            if n.startswith('lib/') and not n.endswith('libandroidx.graphics.path.so'):
                p=Path('eo/build/out/core-android')/n[4:]
            elif n.startswith('assets/') and 'x86_64' in name and not n.startswith(('assets/io/','assets/samples/')):p=gen/n
            else:continue
            if not p.exists() or p.stat().st_size!=i.file_size:
                p.parent.mkdir(parents=True,exist_ok=True)
                with z.open(i) as f,p.open('wb') as out:shutil.copyfileobj(f,out)
# 한국어 맞춤법 사전(hunspell-dict-ko)과 사용 조건을 앱에 함께 넣는다
ko=gen/'assets/editors/runtime/dictionaries/ko_KR'
ko.mkdir(parents=True,exist_ok=True)
for f in Path('D:/Hermes/nmc/dist/NMO/dictionaries/ko_KR').iterdir():
    if f.suffix in ('.aff','.dic','.txt'):shutil.copyfile(f,ko/f.name)
kt=gen/'kotlin'
for p in Path('eo/editors-android').glob('*/src/*/java/**/*.kt'):
    if p.parts[4] not in ('main','native'):continue
    s=p.read_text(encoding='utf8').replace('lib.editors.resources.R','lib.editors.gbase.R')
    if p.stem=='CoEditingConnection':
        s=re.sub(r'import io.socket.*\n','',s.split('    private val server =')[0])+"""
    fun handle(outbox:String) = Unit
    fun disconnect() = Unit
    fun close() = Unit
    fun upload(file:File,contentType:String,documentId:String,token:String):JSONObject? = null
}
"""
    if p.stem=='CommentsUi':
        s=re.sub(r'(?m)^.*(?:import app.documents.shared|private var users:|if \(users.isNotEmpty|messenger\?).*\n','',s)
        s=s[:s.index('    private val messenger:')]+s[s.index('    fun show()'):]
        s=s[:s.index('    private fun suggestMentions')]+s[s.index('    private fun askName'):]
        s=re.sub(r'if \(users.isEmpty\(\)\) Resources.string.editors_comments_hint else Resources.string.editors_comments_hint_mentions','Resources.string.editors_comments_hint',s)
    if p.stem=='Spelling':
        s=s[:s.index('    fun download(name:')]+s[s.index('    private companion object',s.index('    fun download(name:')):]
    if p.stem=='BaseEditorActivity':
        s=s[:s.index('    private fun downloadDictionary')]+"""    private fun downloadDictionary(name:String) = Unit

"""+s[s.index('    private fun checkSpelling'):]
        s=s.replace('val editorConfig = intent.getStringExtra(EditorsContract.KEY_DOC_SERVER)','val editorConfig = (null as String?)')
    write(kt/p.relative_to(p.parents[len(p.parts)-7]),s)
p=next(Path('eo/documents-app-android/toolkit').rglob('EditorsContract.kt'))
s=p.read_text(encoding='utf8').split('class EditorsForResult')[0]
write(kt/p.name,re.sub('import (android|kotlinx).*?\n','',s)+"""
object CrashLog { fun note(issue:Any) { android.util.Log.w("NMO",issue.toString().take(200)) } }
""")
print(len(list(kt.rglob('*.kt'))),'Kotlin sources')
import localize, hooks, hooks2

