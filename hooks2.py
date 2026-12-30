"""대표 지시(2026-12-30 12:43) 범위의 변경: 서명·공유·저장 거절 안내·치던 셀 값. hooks.py 다음에 돈다.
생성된 Kotlin 만 고친다. 바꿀 자리가 없으면 멈춘다."""
from pathlib import Path
root = Path('android/generated')


class Source:
    def __init__(self, name):
        self.path = next(root.rglob(name)); self.s = self.path.read_text(encoding='utf8')

    def swap(self, a, b, count=1):
        assert self.s.count(a) == count, (self.path.name, self.s.count(a), a)
        self.s = self.s.replace(a, b)

    def done(self):
        self.path.write_text(self.s, encoding='utf8')


# ── 편집 화면 ─────────────────────────────────────────────────────────
e = Source('BaseEditorActivity.kt')
e.swap('    private var discardDraft = false\n', '''    private var discardDraft = false
    // 마지막으로 목록에 만든 사본(워드 사본을 공유할 때 쓴다)
    private var lastCopy: File? = null

    // 셀에 치던 글을 먼저 넣고 다음 일을 한다. 그냥 저장하면 화면에 보이는 값이 저장본에 없다
    private fun settle(next: () -> Unit) {
        val ui = spreadsheetUi
        val typed = ui?.takeTyped()
        if (ui == null || typed == null) {
            next()
            return
        }
        lifecycleScope.launch {
            val state = withContext(EditorEngine.dispatcher) {
                runCatching { document?.setCellText(typed) }.onFailure { CrashLog.note(it) }.getOrNull()
            }
            ui.quiet = true
            if (state != null) applyState(state)
            ui.quiet = false
            if (state != null && state.sheet?.warning == null && state.error == null) {
                next()
                return@launch
            }
            ui.typedRefused()
            AlertDialog.Builder(this@BaseEditorActivity)
                .setTitle("셀에 넣지 못했습니다")
                .setMessage("‘${typed.take(80)}’ 은(는) 이 셀에 넣을 수 없는 값입니다. 아직 저장하지 않았습니다.")
                .setPositiveButton("고치기", null)
                .setNegativeButton("이 값 버리기") { _, _ -> ui.dropTyped(); next() }
                .show()
        }
    }

    // 저장을 거절했을 때: 까닭을 알리고, 한글 문서면 워드 사본을 권한다
    private fun refused(error: Int, leaving: Boolean = false, onCopy: ((File) -> Unit)? = null) {
        if (isFinishing || isDestroyed) return
        AlertDialog.Builder(this)
            .setTitle("저장하지 않았습니다")
            .setMessage(saveErrorMessage(error))
            .apply {
                if (extension == "hwpx" || extension == "hwp") setPositiveButton("워드 사본으로 저장") { _, _ ->
                    saveWordCopy { copy ->
                        onCopy?.invoke(copy)
                        if (leaving) { forgetDraft(); finish() }
                    }
                }
                // 임시본은 남겨 둔다: 목록에서 되살릴 수 있다
                if (leaving) setNeutralButton("저장 없이 나가기") { _, _ -> finish() }
                setNegativeButton(Resources.string.editors_stay, null)
            }
            .show()
    }

    private fun saveWordCopy(onDone: (File) -> Unit) {
        val document = document ?: return
        lifecycleScope.launch {
            val file = File(File(cacheDir, "editor-output").apply { mkdirs() }, "$baseName.docx")
            val error = withContext(EditorEngine.dispatcher) {
                file.delete()
                runCatching { exportCopy(document, file, "docx") }.getOrDefault(WRITE_ERROR)
            }
            if (error != 0 || !kr.nmo.Storage.sound(file, "docx", 0, false, file)) {
                toast(saveErrorMessage(if (error == 0) UNSOUND else error))
                return@launch
            }
            lastCopy = null
            toast(deliverCopy(file, "$baseName.docx"))
            lastCopy?.let(onDone)
        }
    }

    /** 공유: 고친 것이 있으면 먼저 저장하고, 저장된 파일을 시스템 공유 창에 넘긴다. */
    internal fun shareDocument() = settle {
        val file = documentUri?.path?.let { File(it) }
        if (file == null) {
            toast(getString(Resources.string.editors_save_failed, WRITE_ERROR))
        } else if (!modified) {
            kr.nmo.Share.open(this, file)
        } else {
            lastCopy = null
            save { error ->
                // HWP 처럼 제 형식으로 쓰지 못하는 문서는 방금 만든 워드 사본을 보낸다
                if (error == 0) kr.nmo.Share.open(this, lastCopy ?: file)
                else refused(error, onCopy = { kr.nmo.Share.open(this, it) })
            }
        }
    }
''')
e.swap('''                kr.nmo.Storage.replace(file,target)
                return getString(Resources.string.editors_file_saved_next_to, target.name)''', '''                kr.nmo.Storage.replace(file,target)
                lastCopy = target
                return getString(Resources.string.editors_file_saved_next_to, target.name)''')
e.swap('findViewById<View>(R.id.toolFile).setOnClickListener { fileUi.showMenu(it) }',
       'findViewById<View>(R.id.toolFile).setOnClickListener { anchor -> settle { fileUi.showMenu(anchor) } }')
e.swap('    private fun leave() {\n', '    private fun leave() = settle { leaveNow() }\n\n    private fun leaveNow() {\n')
e.swap('''    private fun saveNow() =
        save { error -> if (error == 0) toast(getString(Resources.string.editors_saved)) else toast(saveErrorMessage(error)) }
''', '''    private fun saveNow() = settle {
        save { error -> if (error == 0) toast(getString(Resources.string.editors_saved)) else refused(error) }
    }
''')
e.swap('''            } else if (!isFinishing) {
                AlertDialog.Builder(this)
                    .setTitle(Resources.string.editors_leave_unsaved_title)
                    .setMessage(saveErrorMessage(error))
                    .setPositiveButton(Resources.string.editors_leave) { _, _ -> finish() }
                    .setNegativeButton(Resources.string.editors_stay, null)
                    .show()
            }
''', '''            } else {
                refused(error, leaving = true)
            }
''')
# 저장본을 다시 열 수 있을 때만 앱 안의 문서를 바꾼다
e.swap('''        val error = document.save(file.path, extension)
        if (error != 0) return error
        val written = runCatching {''', '''        val error = document.save(file.path, extension)
        if (error != 0) return error
        if (!kr.nmo.Storage.sound(file, extension, if (isPdfEditor) document.pageCount else 0, documentPassword.isNotEmpty(), textFile ?: file)) {
            Log.e(TAG, "저장본을 다시 열 수 없음 ${file.length()}")
            file.delete()
            document.execute("Asc.editor.SetDocumentModified(true)")
            return UNSOUND
        }
        if (isPdfEditor && kr.nmo.Storage.shifted(file)) {
            file.delete()
            document.execute("Asc.editor.SetDocumentModified(true)")
            return kr.nmo.Storage.MOVED
        }
        val written = runCatching {''')
e.swap('''    private fun saveErrorMessage(error: Int): String =
        if(error == -701) "이 변경은 HWPX에 안전하게 반영할 수 없습니다. 계속 편집을 누르고 다른 이름으로 저장에서 DOCX를 선택하세요."
        else if (error == UNSUPPORTED_FORMAT) getString(Resources.string.editors_save_unsupported, extension)
        else getString(Resources.string.editors_save_failed, error)
''', '''    internal fun saveErrorMessage(error: Int): String {
        val kept = " 원래 파일은 그대로 있습니다. 워드 사본으로 저장하면 고친 내용이 남습니다."
        return when (error) {
            kr.nmo.Refused.STRUCTURE -> "줄을 더하거나 합친 것, 표의 짜임을 바꾼 것은 한글 파일(HWPX)에 저장할 수 없습니다.$kept"
            kr.nmo.Refused.LOOK -> "글자 모양이나 문단 모양을 바꾼 것은 한글 파일(HWPX)에 저장할 수 없습니다.$kept"
            kr.nmo.Refused.OBJECT -> "그림, 메모, 머리말, 각주를 바꾼 것은 한글 파일(HWPX)에 저장할 수 없습니다.$kept"
            kr.nmo.Refused.UNSURE -> "고친 글이 한글 파일(HWPX)의 제자리에 들어갔는지 확인하지 못했습니다.$kept"
            kr.nmo.Storage.MOVED -> "$MOVED_PAGE 저장하지 않았고, 원래 파일은 그대로 있습니다."
            UNSOUND -> "저장한 파일을 다시 열어 보지 못해 기존 파일을 바꾸지 않았습니다. 다시 저장해 보세요."
            UNSUPPORTED_FORMAT -> getString(Resources.string.editors_save_unsupported, extension)
            else -> getString(Resources.string.editors_save_failed, error)
        }
    }
''')
e.swap('        const val WRITE_ERROR = -2\n', '        const val WRITE_ERROR = -2\n        const val UNSOUND = -705\n        const val MOVED_PAGE = "가장자리를 잘라냈거나 시작점을 옮긴 PDF 쪽입니다. 여기에 넣은 것은 다른 자리로 밀려 저장됩니다."\n')
# 저장 형식: PDF 는 PDF 만. HWP 는 워드가 먼저이고 글자만 옮기는 HWPX 는 경고가 있는 항목으로만
e.swap('''    private fun copyFormats(): List<String> {
''', '''    private fun copyFormats(): List<String> {
        if (isPdfEditor) return listOf("pdf")
''')
e.swap('listOfNotNull("hwpx".takeIf { hangul != null },', 'listOfNotNull("hwpx".takeIf { hangul != null && extension == "hwpx" },')
e.swap('''                if (extension=="hwp" && hangul!=null) menu.add("HWPX로 저장")''', '''                if (extension=="hwp" && hangul!=null) menu.add("글자만 HWPX로 저장")''')
e.swap('''                        .setTitle("HWPX 사본 만들기")
                        .setMessage("텍스트만 변환합니다. 표, 그림, 서식과 배치는 유지되지 않습니다. 원본 HWP는 그대로 둡니다.")
                        .setNegativeButton("취소",null).setPositiveButton("변환"){_,_->''', '''                        .setTitle("글자만 HWPX로 저장")
                        .setMessage("글자만 옮깁니다. 표, 그림, 글자 모양과 배치는 사라집니다. 표와 모양을 남기려면 워드 사본으로 저장하세요. 원래 HWP는 그대로 있습니다.")
                        .setPositiveButton("워드 사본으로 저장"){_,_-> saveWordCopy { } }
                        .setNegativeButton("취소",null).setNeutralButton("글자만 저장"){_,_->''')
# 흰 바탕에 흰 시계·전파 표시가 보이지 않던 것
e.swap('''        setResult(EditorsContract.RESULT_FAILED_OPEN)

        val uri = intent.data
''', '''        setResult(EditorsContract.RESULT_FAILED_OPEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val uri = intent.data
''')
e.swap('                documentUi?.addDocumentItems(menu)\n', '                if (extension != "hwpx") documentUi?.addDocumentItems(menu)\n')
# 한글 파일에는 글자 수정만 저장되므로 모양을 바꾸는 도구와 메모 쓰기를 두지 않는다
e.swap('canComment = isEditable || editAccess() == EditorsContract.INTERNAL_EDIT_ACCESS_COMMENT,',
       'canComment = extension != "hwpx" && !pdfTurned && (isEditable || editAccess() == EditorsContract.INTERNAL_EDIT_ACCESS_COMMENT),')
e.swap('''        bindToolbar()
        if (fillsForms()) {''', '''        bindToolbar()
        if (extension == "hwpx") {
            FILLING_HIDDEN_TOOLS.forEach { findViewById<View>(it).isVisible = false }
            findViewById<View>(R.id.editorToolbar).isVisible = false
            documentView.tableActions = emptyList()
            documentView.drawingActions = emptyList()
            Toast.makeText(this, "한글 파일은 글자를 고친 것만 저장됩니다. 줄이나 모양을 바꾸려면 워드 사본을 쓰세요.", Toast.LENGTH_LONG).show()
        }
        if (fillsForms()) {''')
# ── PDF 서명 ──
# 옆으로 돌려 저장된 쪽이 있는 문서: 서명과 그림만(bridge.js 가 저장할 때 자리를 바꾼다)
e.swap('    private var lastCopy: File? = null\n', '''    private var lastCopy: File? = null
    // 옆으로 돌려 저장된 쪽이 있는 PDF: 펜·글상자·메모는 제자리에 저장되지 않아 숨긴다
    private var pdfTurned = false
''')
e.swap('document.execute(assets.open("bridge.js").bufferedReader().use { it.readText() })', '''document.execute(assets.open("bridge.js").bufferedReader().use { it.readText() })
                pdfTurned = document.isPdf && document.execute("String(eoEngine.nmo.turned)") == "true"
                if (isSpreadsheet) Log.i("NMO", "값이 비어 계산한 식 ${document.execute("String(eoEngine.nmo.filled)")}")''')
e.swap('listOf(R.id.toolSign, R.id.toolPen, R.id.toolTextBox).forEach { findViewById<View>(it).isVisible = !selected }',
       '''findViewById<View>(R.id.toolSign).isVisible = !selected
        listOf(R.id.toolPen, R.id.toolTextBox).forEach { findViewById<View>(it).isVisible = !selected && !pdfTurned }''')
e.swap('        findViewById<View>(R.id.toolPen).isVisible = true\n', '        findViewById<View>(R.id.toolPen).isVisible = !pdfTurned\n')
e.swap('        findViewById<View>(R.id.toolTextBox).isVisible = true\n', '''        findViewById<View>(R.id.toolTextBox).isVisible = !pdfTurned
        if (pdfTurned) Toast.makeText(this, "옆으로 돌려 저장된 쪽이 있는 PDF 입니다. 서명과 그림만 넣을 수 있습니다.", Toast.LENGTH_LONG).show()
''')
e.swap('''    ) else listOfNotNull(
        getString(Resources.string.editors_pdf_highlight)''', '''    ) else if (pdfTurned) emptyList() else listOfNotNull(
        getString(Resources.string.editors_pdf_highlight)''')
e.swap('''        findViewById<View>(R.id.toolSign).isVisible = true
        findViewById<View>(R.id.toolSign).setOnClickListener { SignaturePad(this) { picture, aspect -> placeSignature(picture, aspect) }.show() }
''', '''        labelSignTool()
        findViewById<View>(R.id.toolSign).isVisible = true
        findViewById<View>(R.id.toolSign).setOnClickListener {
            if (penOn) setPen(null, 0.0)
            SignaturePad(this) { picture, aspect -> placeSignature(picture, aspect) }.show()
        }
''')
e.swap('''    // A drawn signature, 50 mm wide in the middle of the page shown, selected to be moved
    private fun placeSignature(picture: File, aspect: Float) {
        val document = document ?: return
        val page = documentView.visiblePage()
''', '''    // 서명 단추는 그림만으로 알아보기 어려워 글자를 붙인다
    private fun labelSignTool() {
        val icon = findViewById<View>(R.id.toolSign) as? ImageButton ?: return
        val group = icon.parent as ViewGroup
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (n * density).toInt()
        val color = getColorStateList(Resources.color.editors_tool_icon)
        val button = TextView(this).apply {
            id = R.id.toolSign
            text = getString(Resources.string.editors_sign)
            contentDescription = "손글씨 서명 넣기"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(color)
            setPaddingRelative(dp(12), 0, dp(14), 0)
            compoundDrawablePadding = dp(6)
            setCompoundDrawablesRelativeWithIntrinsicBounds(Resources.drawable.ic_editor_sign, 0, 0, 0)
            compoundDrawableTintList = color
            setBackgroundResource(Resources.drawable.editor_tool_background)
        }
        val at = group.indexOfChild(icon)
        group.removeView(icon)
        group.addView(button, at, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)))
    }

    // 그린 서명을 지금 보이는 곳의 가운데에 폭 50mm 로 놓는다. 고른 채로 두어 바로 옮기고 크기를 바꾼다
    private fun placeSignature(picture: File, aspect: Float) {
        val document = document ?: return
        val center = documentView.clearestPlace()
        val page = center?.first ?: documentView.visiblePage()
''')
e.swap('''            val width = minOf(50.0, size.widthMm * 0.8)
            val height = width / aspect
            edit { placeImage(name, bounds.outWidth, bounds.outHeight, page, (size.widthMm - width) / 2, (size.heightMm - height) / 2, width, height) }
''', '''            val width = minOf(50.0, size.widthMm * 0.8, size.heightMm * 0.4 * aspect)
            val height = width / aspect
            val x = ((center?.second ?: (size.widthMm / 2)) - width / 2).coerceIn(0.0, size.widthMm - width)
            val y = ((center?.third ?: (size.heightMm / 2)) - height / 2).coerceIn(0.0, size.heightMm - height)
            edit { placeImage(name, bounds.outWidth, bounds.outHeight, page, x, y, width, height) }
            // 제자리에 저장되지 않는 쪽이면 지금 알려 준다(저장할 때 가서 거절하지 않게)
            val moved = withContext(EditorEngine.dispatcher) {
                val probe = File(cacheDir, "place.pdf")
                try {
                    runCatching { kr.nmo.Storage.copy(document, probe, "pdf") }.getOrDefault(0) == kr.nmo.Storage.MOVED
                } finally {
                    probe.delete()
                }
            }
            if (moved) {
                edit { undo() }
                AlertDialog.Builder(this@BaseEditorActivity).setTitle("이 쪽에는 서명을 넣을 수 없습니다")
                    .setMessage(MOVED_PAGE).setPositiveButton("확인", null).show()
            } else {
                Toast.makeText(this@BaseEditorActivity, "끌어서 옮기고, 모서리 점으로 크기를 맞춘 뒤 저장하세요.", Toast.LENGTH_LONG).show()
            }
''')
# 암호가 걸린 PDF(편집기가 아니라 단순 화면으로 열린다): 단추에 글자를 붙이고, 자리가 밀리는 쪽은 넣지 않는다
e.swap('''        findViewById<View>(R.id.toolSign).isVisible = true
        findViewById<View>(R.id.toolSign).setOnClickListener {
            SignaturePad(this) { picture, aspect ->
                toast(getString(Resources.string.editors_sign_tap))''', '''        labelSignTool()
        findViewById<View>(R.id.toolSign).isVisible = true
        findViewById<View>(R.id.toolSign).setOnClickListener {
            SignaturePad(this) { picture, aspect ->
                toast(getString(Resources.string.editors_sign_tap))''')
e.swap('val error = withContext(EditorEngine.dispatcher) { document.saveWithChanges(target.path, markups, images, author) }',
       '''val error = withContext(EditorEngine.dispatcher) {
                val code = document.saveWithChanges(target.path, markups, images, author)
                if (code == 0 && kr.nmo.Storage.shifted(target, turned = true)) kr.nmo.Storage.MOVED else code
            }''')
e.swap('            if (error != 0) toast(getString(Resources.string.editors_save_failed, error))\n            val file = if (error == 0) target else current\n',
       '''            if (error == kr.nmo.Storage.MOVED) {
                AlertDialog.Builder(this@BaseEditorActivity).setTitle("이 쪽에는 넣을 수 없습니다")
                    .setMessage("암호가 걸린 PDF 에서 옆으로 돌렸거나 가장자리를 잘라낸 쪽은 넣은 자리가 밀립니다. 넣지 않았고, 원래 파일은 그대로 있습니다.")
                    .setPositiveButton("확인", null).show()
            } else if (error != 0) toast(getString(Resources.string.editors_save_failed, error))
            val file = if (error == 0) target else current
''')
e.done()

# ── 문서 화면 ─────────────────────────────────────────────────────────
v = Source('DocumentView.kt')
v.swap('''    /** Scrolls to the top of [page], or to [yMm] from it. */
''', '''    /** 새 서명을 놓을 곳: 가장 많이 보이는 쪽에서 보이는 부분의 가운데(짧은 첫 쪽·끝 쪽도 고를 수 있게). */
    fun clearestPlace(): Triple<Int, Double, Double>? {
        val best = visiblePages().map { page ->
            val top = pageTop(page)
            val tall = pageHeights[page] * zoom
            val from = maxOf(top, 0f)
            val to = minOf(top + tall, height.toFloat())
            Triple(page, Math.round((to - from) / tall * 20), (from + to) / 2)
        }.sortedWith(compareByDescending<Triple<Int, Int, Float>> { it.second }.thenBy { Math.abs(it.third - height / 2f) }).firstOrNull() ?: return null
        return toPage(width / 2f, best.third)?.let { Triple(it.page, it.xMm, it.yMm) }
    }

    /** Scrolls to the top of [page], or to [yMm] from it. */
''')
v.done()

# ── 서명 그리는 창 ─────────────────────────────────────────────────────
s = Source('SignaturePad.kt')
s.swap('''            .setView(FrameLayout(context).apply {
                setPaddingRelative(padding, 0, padding, 0)
                addView(pad, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (200 * context.resources.displayMetrics.density).toInt()))
            })
''', '''            .setView(android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPaddingRelative(padding, 0, padding, 0)
                addView(android.widget.TextView(context).apply {
                    text = "손가락으로 쓴 서명 그림을 넣습니다. 인증서로 하는 전자서명이 아닙니다."
                    textSize = 14f
                    setPaddingRelative(padding / 2, padding / 4, padding / 2, padding / 2)
                })
                addView(pad, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (200 * context.resources.displayMetrics.density).toInt()))
            })
''')
s.swap('.setNegativeButton(android.R.string.cancel, null)', '.setNegativeButton(Resources.string.editors_cancel, null)')
s.swap('''                val signature = pad.export() ?: return@setOnClickListener
''', '''                val signature = pad.export()
                if (signature == null) {
                    android.widget.Toast.makeText(context, "서명을 먼저 그려 주세요.", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
''')
s.done()

# ── 파일 메뉴 ─────────────────────────────────────────────────────────
f = Source('FileUi.kt')
f.swap('{ share(formats.first()) }', '{ (activity as BaseEditorActivity).shareDocument() }')
f.swap('''            Triple(Resources.string.editors_file_share_pdf, Resources.drawable.ic_editor_export) { share("pdf") }
        )
''', '''            Triple(Resources.string.editors_file_share_pdf, Resources.drawable.ic_editor_export) { share("pdf") }
            // 이미 PDF 인 문서에는 PDF 로 바꾸는 항목이 필요 없다
        ).filter { (label, _, _) ->
            formats != listOf("pdf") || (label != Resources.string.editors_file_export_pdf && label != Resources.string.editors_file_share_pdf)
        }
''')
f.swap('toast(activity.getString(Resources.string.editors_save_failed, error))', 'AlertDialog.Builder(activity).setMessage((activity as BaseEditorActivity).saveErrorMessage(error)).setPositiveButton("확인", null).show()')
f.done()

# ── 엑셀 입력줄 ────────────────────────────────────────────────────────
x = Source('SpreadsheetUi.kt')
x.swap('''    private fun isEditingFormula() =''', '''    /** 치고 아직 넣지 않은 글을 꺼낸다. 저장·공유·나가기 전에 셀에 넣는다. */
    fun takeTyped(): String? = takePending()?.also { suggestions?.dismiss() }

    /** 넣지 못했다: 치던 글을 그대로 두고 다시 고치게 한다. */
    fun typedRefused() {
        entering = false
    }

    /** 저장·공유·나가기 길에서는 대화 상자가 까닭을 말하므로 짧은 알림을 겹쳐 띄우지 않는다. */
    var quiet = false

    fun dropTyped() {
        entering = false
        cellText.setText(sheet?.text.orEmpty())
        cellText.setSelection(cellText.length())
        sheetView.editingText = null
    }

    private fun isEditingFormula() =''')
# -300 ~ -310 은 식을 읽지 못한 것이다. '병합된 셀' 이라고 알리면 엉뚱하다
x.swap('newSheet.warning?.let { toast(activity.getString(Resources.string.editors_cells_refused, it)) }',
       '''newSheet.warning?.let {
            if (!quiet) toast(
                if (it in -310..-300) "식이 끝나지 않았거나 잘못되어 셀에 넣지 못했습니다."
                else activity.getString(Resources.string.editors_cells_refused, it)
            )
        }''')
x.done()
print('hooks2 적용')

# ── 맞춤법 ────────────────────────────────────────────────────────────
# 한글 문서도 글자 언어가 en-US 로 적힌 일이 많다. 적힌 언어 대신 낱말의 글자를 보고 사전을 고른다
sp = Source('Spelling.kt')
sp.swap('val speller = speller(languages.optInt(w))', 'val speller = speller(languageOf(words.getString(w), languages.optInt(w)))')
sp.swap('groupBy { languages.optInt(it) }', 'groupBy { languageOf(words.getString(it), languages.optInt(it)) }')
sp.swap('    private fun speller(lcid: Int): Speller? {', '''    private fun languageOf(word: String, lcid: Int): Int = when {
        word.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' } -> KOREAN
        lcid == KOREAN && word.any { it in 'a'..'z' || it in 'A'..'Z' } -> ENGLISH
        else -> lcid
    }

    private fun speller(lcid: Int): Speller? {''')
sp.swap('        const val MAX_SUGGESTIONS = 5\n', '        const val MAX_SUGGESTIONS = 5\n        const val KOREAN = 1042\n        const val ENGLISH = 1033\n')
# 한국어 사전은 읽는 데 몇 초 걸린다. 엔진 스레드에서 읽으면 그동안 입력이 밀리므로 먼저 뒤에서 읽어 둔다
sp.swap('private val spellers = mutableMapOf<String, Speller?>()', 'private val spellers = java.util.concurrent.ConcurrentHashMap<String, Speller>()')
sp.swap('spellers.values.forEach { it?.add(word) }', 'spellers.values.forEach { it.add(word) }')
sp.swap('        spellers.entries.removeAll { it.value == null }\n', '')
sp.swap("""        return spellers.getOrPut(name) {
            dictionaries.files(name)?.let { (aff, dic) -> createSpeller(aff, dic) }
                ?.also { speller -> userWords.forEach { speller.add(it) } }
        }
""", """        return spellers[name] ?: load(name)
""")
sp.swap('    private fun speller(lcid: Int): Speller? {', """    @Synchronized
    private fun load(name: String): Speller? = spellers[name]
        ?: dictionaries.files(name)?.let { (aff, dic) -> createSpeller(aff, dic) }
            ?.also { speller -> userWords.forEach { speller.add(it) }; spellers[name] = speller }

    /** 사전을 미리 읽는다. 엔진 스레드 밖에서 부른다. */
    fun preload() { speller(KOREAN); speller(ENGLISH) }

    private fun speller(lcid: Int): Speller? {""")
sp.swap("    /** Call on the engine's thread ([EditorEngine.dispatcher]). */\n", '    @Synchronized\n')
sp.done()
e = Source('BaseEditorActivity.kt')
e.swap("""        edit {
            spellService = EditorSpelling.service(this@BaseEditorActivity)
            setSpellLanguages(dictionaries.installedLanguages())
        }
""", """        lifecycleScope.launch {
            val service = withContext(Dispatchers.IO) { EditorSpelling.service(applicationContext).also { it.preload() } }
            if (!spellCheckOn) return@launch
            edit {
                spellService = service
                setSpellLanguages(dictionaries.installedLanguages())
            }
        }
""")
# 다크모드: 어두울 때는 상태줄 글자를 밝게
e.swap('window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR', 'kr.nmo.Palette.bars(this, window)')
# 방금 친 글자가 아직 '바뀜'으로 잡히지 않았을 때 저장이 꺼져 있거나, 나가면서 묻지 않고 버리던 문제:
# 엔진에 남은 입력을 다 넣은 뒤의 상태를 물어보고 정한다
e.swap(') { saveNow() }.isEnabled = modified', ') { saveNow() }')
e.swap('    private fun saveNow() = settle {\n        save {', """    private var asking = false
    private fun settled(next: () -> Unit) = settle {
        val editor = document
        if (modified || editor == null) next()
        else if (!asking) {
            asking = true
            lifecycleScope.launch {
                val state = kotlinx.coroutines.withTimeoutOrNull(8000) {
                    withContext(EditorEngine.dispatcher) { runCatching { editor.state() }.getOrNull() }
                }
                asking = false
                if (isFinishing || isDestroyed) return@launch
                // 답이 없으면 바뀐 것으로 본다: 묻지 않고 버리는 것보다 낫다
                if (state != null) applyState(state) else modified = true
                next()
            }
        }
    }

    private fun saveNow() = settled {
        if (!modified) toast("바뀐 내용이 없습니다")
        else save {""")
e.swap('    private fun leave() = settle { leaveNow() }', '    private fun leave() = settled { leaveNow() }')
e.done()
