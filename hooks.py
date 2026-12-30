from pathlib import Path
import shutil
root=Path('android/generated')
for name,src in [('bridge.js','shared/bridge.js'),('blank.hwpx','assets/blank.hwpx'),('LICENSE','eo/LICENSE')]:
    shutil.copyfile(src,root/'assets'/name)
def patch(s,a,b):
    assert a in s,a
    return s.replace(a,b)
p=next(root.rglob("BaseEditorActivity.kt"))
s=p.read_text(encoding="utf8")
s=patch(s,'    private var modified = false','''    private var modified = false
    private var hangul: kr.nmo.Hangul? = null
    private var snapshotPending = false
    private var discardDraft = false

    private fun scheduleDraft() {
        if(snapshotPending || !modified || saving || isFinishing || discardDraft) return
        val editor = document ?: return
        val name = documentUri?.lastPathSegment ?: return
        snapshotPending = true
        lifecycleScope.launch {
            delay(3800)
            if (modified && !saving && !isFinishing && !discardDraft && document === editor) {
                withContext(EditorEngine.dispatcher) {
                    runCatching { kr.nmo.Storage.snapshot(this@BaseEditorActivity, editor, name) }
                        .onFailure { Log.w("NMO","draft failed",it) }
                }
            }
            snapshotPending = false
        }
    }
    private fun forgetDraft() {
        discardDraft = true
        documentUri?.lastPathSegment?.let { name ->
            CoroutineScope(EditorEngine.dispatcher).launch { kr.nmo.Storage.draft(this@BaseEditorActivity,name).delete() }
        }
    }
    internal fun exportCopy(doc:EditorDocument,file:File,format:String):Int =
        if(format=="hwpx") hangul?.save(doc,file) ?: -701 else kr.nmo.Storage.copy(doc,file,format)
''')
s=patch(s,'document.setTranslations(EditorTranslations.sdkjs(this@BaseEditorActivity))','''document.setTranslations(EditorTranslations.sdkjs(this@BaseEditorActivity))
                document.execute(assets.open("bridge.js").bufferedReader().use { it.readText() })
                if(file.extension.lowercase() in listOf("hwpx","hwp")) {
                    hangul = runCatching { kr.nmo.Hangul(this@BaseEditorActivity,file,document) }.onFailure {Log.e("NMO","HWPX init",it)}.getOrNull()
                }''')
s=patch(s,'modified = state.modified','modified = state.modified\n        scheduleDraft()')
s=patch(s,'if (modified && !isChangingConfigurations && coEditingUi == null) save {}','if(modified && !isChangingConfigurations) scheduleDraft()')
s=patch(s,'.setNegativeButton(Resources.string.editors_discard) { _, _ -> finish() }','.setNegativeButton(Resources.string.editors_discard) { _, _ -> forgetDraft(); finish() }')
s=patch(s,'saveInto(document, uri) to runCatching','runCatching { saveInto(document, uri) }.onFailure { Log.e("NMO","save failed",it) }.getOrDefault(WRITE_ERROR) to runCatching')
s=patch(s,'if (!isDestroyed && state != null) applyState(state)','''if (!isDestroyed && state != null) applyState(state)
            modified = error != 0
            if (error == 0) documentUri?.lastPathSegment?.let { kr.nmo.Storage.draft(this@BaseEditorActivity,it).delete() }''')
s=patch(s,'if (extension !in WRITABLE_FORMATS) {','''if (extension == "hwpx") {
            val output = File(cacheDir,"updated.hwpx")
            val code = hangul?.save(document,output) ?: -701
            if (code==0) {
                kr.nmo.Storage.publish(this,uri,output)
                document.execute("Asc.editor.SetUnchangedDocument()")
            }
            return code
        }
        if (extension !in WRITABLE_FORMATS) {''')
s=patch(s,'documentSaved = extension in WRITABLE_FORMATS','documentSaved = extension in WRITABLE_FORMATS || extension=="hwpx"')
s=patch(s,'contentResolver.openOutputStream(uri, "wt")?.use { output -> file.inputStream().use { it.copyTo(output) } }','kr.nmo.Storage.publish(this,uri,file)')
s=patch(s,'contentResolver.openOutputStream(uri!!, "wt")?.use { output -> file!!.inputStream().use { it.copyTo(output) } }','kr.nmo.Storage.publish(this@BaseEditorActivity,uri!!,file!!)')
s=patch(s,'if (!written) toast(getString(Resources.string.editors_save_failed, WRITE_ERROR))','if (!written) { pdfEdited=true; toast(getString(Resources.string.editors_save_failed, WRITE_ERROR));return@launch }')
s=patch(s,'return (listOfNotNull(extension.takeIf','return (listOfNotNull("hwpx".takeIf { hangul != null }, extension.takeIf')
s=patch(s,'if (error == UNSUPPORTED_FORMAT) getString','if(error == -701) "이 변경은 HWPX에 안전하게 반영할 수 없습니다. 계속 편집을 누르고 다른 이름으로 저장에서 DOCX를 선택하세요."\\n        else if (error == UNSUPPORTED_FORMAT) getString'.replace('\\n','\n'))
s=patch(s,'val target = uniqueFile(folder, name)','val target = uniqueFile(folder, File(name).name)')
s=patch(s,'file.copyTo(target, overwrite = true)','kr.nmo.Storage.replace(file,target)')
s=patch(s,'if (canSave()) item(Resources.string.editors_save,','''if (extension=="hwp" && hangul!=null) menu.add("HWPX로 저장").setOnMenuItemClickListener {
                    val editor=document ?: return@setOnMenuItemClickListener false
                    android.app.AlertDialog.Builder(this@BaseEditorActivity)
                        .setTitle("HWPX 사본 만들기")
                        .setMessage("텍스트만 변환합니다. 표, 그림, 서식과 배치는 유지되지 않습니다. 원본 HWP는 그대로 둡니다.")
                        .setNegativeButton("취소",null).setPositiveButton("변환"){_,_->
                    lifecycleScope.launch {
                        val out=File(cacheDir,"converted.hwpx")
                        val result=withContext(EditorEngine.dispatcher){exportCopy(editor,out,"hwpx")}
                        toast(if(result==0) deliverCopy(out,"$baseName.hwpx") else saveErrorMessage(result))
                    }
                    }.show()
                    true
                }
                if (canSave()) item(Resources.string.editors_save,''')
s=patch(s,'getBoolean(KEY_SPELL_CHECK, true)','getBoolean(KEY_SPELL_CHECK, false)')
# w720dp can change while rotating the same phone. Keep the choice for this document.
s=patch(s,'private var mobileViewChosen: Boolean','''private val mobileAtOpen by lazy { !resources.getBoolean(R.bool.editor_side_panels) }
    private var mobileViewChosen: Boolean''')
s=patch(s,'getBoolean(MOBILE_VIEW, !resources.getBoolean(R.bool.editor_side_panels))','getBoolean(MOBILE_VIEW, mobileAtOpen)')
s=patch(s,'state.navigate?.let { documentView.goToPage(it.page, it.yMm.toFloat()) }','''state.navigate?.let {
            documentView.goToPage(it.page, it.yMm.toFloat())
            if (state.mobileView && state.cursor != null && documentView.hasFocus()) documentView.post { documentView.revealAfterResize() }
        }''')
p.write_text(s,encoding="utf8")
p=next(root.rglob("DocumentView.kt"))
s=p.read_text(encoding="utf8")
s=patch(s,'private fun scrollToCursor() {','''internal fun revealAfterResize() {
        scrollToCursor()
        invalidate()
    }
    private fun scrollToCursor() {''')
s=patch(s,'val margin = 48 * density\n        var dx','val margin = min(48 * density, max(0f, (height - (bottom - top)) / 2f))\n        var dx')
s=patch(s,'if (h < oldh && editorState?.cursor != null) scrollToCursor()','if ((h < oldh || w != oldw) && editorState?.cursor != null) scrollToCursor()')
p.write_text(s,encoding="utf8")
p=next(root.rglob('FileUi.kt'))
s=p.read_text(encoding='utf8')
s=patch(s,'document.save(file.path, format)','(activity as BaseEditorActivity).exportCopy(document,file,format)')
p.write_text(s,encoding='utf8')

