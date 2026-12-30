package kr.nmo

import android.content.Context
import android.util.Log
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import lib.editors.base.engine.EditorDocument
import lib.editors.base.engine.EditorEngine
import lib.x2t.X2t

/**
 * 한글 문서의 저장. HWPX 는 고친 글만 원본의 제자리에 넣고, 저장본을 변환기로 다시 읽어 화면의 글과
 * 같을 때만 성공으로 친다. 조금이라도 확실하지 않으면 [Refused] 의 번호를 돌려주고 파일을 바꾸지 않는다.
 * HWP 는 글자만 새 HWPX 로 옮긴다. 엔진 스레드에서 부른다.
 */
class Hangul(private val c: Context, input: File, doc: EditorDocument) {
    private val source = input.extension.equals("hwpx", true)
    private val dir = File(c.cacheDir, "hangul").apply { mkdirs() }
    // 다른 문서를 열면 편집기의 입력 폴더가 비워지므로 원본을 따로 둔다
    private val origin = File(dir, "origin-${System.nanoTime()}.hwpx")
    private val initial: DocxView?
    private var base: DocxView? = null

    init {
        dir.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 3 * 86_400_000L }.forEach { it.delete() }
        if (source) input.copyTo(origin, overwrite = true)
        initial = if (source) screen(doc) else null
    }

    fun save(doc: EditorDocument, out: File): Int = try {
        out.delete()
        if (source) merge(doc, out) else plainText(doc, out)
        0
    } catch (e: Refused) {
        Log.w("NMO", "HWPX 거절 ${e.code}: ${e.message}")
        out.delete()
        e.code
    } catch (e: Exception) {
        Log.e("NMO", "HWPX 저장 실패", e)
        out.delete()
        Refused.UNSURE
    }

    private inline fun <T> temporary(suffix: String, block: (File) -> T): T {
        val f = File(dir, "tmp-${System.nanoTime()}$suffix")
        try { return block(f) } finally { f.delete() }
    }

    /** 지금 화면의 문서 */
    private fun screen(doc: EditorDocument): DocxView = temporary(".docx") { f ->
        check(Storage.copy(doc, f, "docx") == 0) { "DOCX 내보내기" }
        ZipFile(f).use { DocxView.read(it) }
    }

    /** 파일로 있는 HWPX 를 편집기와 상관없이 변환기로 읽은 것 */
    private fun reread(hwpx: File): DocxView = temporary(".docx") { f ->
        val work = File(dir, "work-${System.nanoTime()}").apply { mkdirs() }
        try {
            val task = File(work, "task.xml")
            fun tag(name: String, value: Any) = "<$name>${Xml.escape(value.toString())}</$name>"
            task.writeText(
                """<?xml version="1.0" encoding="utf-8"?><TaskQueueDataConvert xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:xsd="http://www.w3.org/2001/XMLSchema">""" +
                    tag("m_sKey", "nmo") + tag("m_nFormatTo", DOCX) + tag("m_sFileFrom", hwpx.path) + tag("m_sFileTo", f.path) +
                    tag("m_sTempDir", File(work, "t").apply { mkdirs() }.path) + tag("m_sFontDir", File(EditorEngine.runtimeDir(c), "fonts").path) +
                    tag("m_bEmbeddedFonts", false) + tag("m_bIsNoBase64", true) + "</TaskQueueDataConvert>"
            )
            val code = X2t.convertFile(task.path)
            if (code != 0 || f.length() == 0L) throw Refused(Refused.UNSURE, "저장본을 다시 읽지 못함 $code")
            ZipFile(f).use { DocxView.read(it) }
        } finally { work.deleteRecursively() }
    }

    private fun merge(doc: EditorDocument, out: File) {
        val old = initial ?: throw Refused(Refused.UNSURE, "처음 상태가 없음")
        val now = screen(doc)
        val changes = Compare.changes(old, now)
        // 고친 것을 모두 되돌린 때: 원본 그대로
        if (changes.isEmpty()) { origin.copyTo(out, overwrite = true); return }
        ZipFile(origin).use { z ->
            val sections = z.entries().asSequence().map { it.name }.filter { SECTION.matches(it) }
                .sortedBy { SECTION.matchEntire(it)!!.groupValues[1].toInt() }
                .map { HwpxSection(it, z.getInputStream(z.getEntry(it)).use { s -> s.readBytes() }.toString(Charsets.UTF_8)) }.toList()
            val edited = HwpxMerge.apply(sections, old, changes)
            edited.values.forEach { Xml.parse(it) }
            write(z, out, edited.mapValues { it.value.toByteArray() } + (PREVIEW to preview(now)))
        }
        Compare.verify(base ?: reread(origin).also { base = it }, reread(out), old, now, changes)
        Log.i("NMO", "HWPX 저장 확인 ${changes.size}곳")
    }

    private fun plainText(doc: EditorDocument, out: File) {
        val now = screen(doc)
        val lines = now.paragraphs.map { p -> p.plain.map { if (it < ' ') ' ' else it }.joinToString("") }
        if (lines.none { it.isNotBlank() }) throw Refused(Refused.UNSURE, "글이 없음")
        temporary(".hwpx") { blank ->
            c.assets.open("blank.hwpx").use { i -> blank.outputStream().use { i.copyTo(it) } }
            ZipFile(blank).use { z ->
                val name = "Contents/section0.xml"
                val raw = z.getInputStream(z.getEntry(name)).use { it.readBytes() }.toString(Charsets.UTF_8)
                val body = lines.withIndex().joinToString("") { (i, t) ->
                    """<hp:p id="${i + 1}" paraPrIDRef="0" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="0"><hp:t>${Xml.escape(t)}</hp:t></hp:run></hp:p>"""
                }
                val edited = raw.replace("</hs:sec>", "$body</hs:sec>")
                Xml.parse(edited)
                write(z, out, mapOf(name to edited.toByteArray(), PREVIEW to preview(now)))
            }
        }
        fun solid(l: List<String>) = l.map { Compare.loose(it).trim() }.filter { it.isNotEmpty() }
        if (solid(reread(out).paragraphs.map { it.text }) != solid(lines)) throw Refused(Refused.UNSURE, "옮긴 글이 화면과 다름")
    }

    private fun preview(d: DocxView) = d.paragraphs.joinToString("\r\n") { it.plain }.toByteArray()

    private fun write(z: ZipFile, out: File, changed: Map<String, ByteArray>) {
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            for (entry in z.entries().asSequence().toList().sortedBy { it.name != "mimetype" }) {
                val e = ZipEntry(entry.name)
                if (entry.name == "mimetype") { e.method = ZipEntry.STORED; e.size = entry.size; e.crc = entry.crc }
                zip.putNextEntry(e)
                changed[entry.name]?.let { zip.write(it) } ?: z.getInputStream(entry).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private companion object {
        // core/Common/OfficeFileFormats.h 의 AVS_OFFICESTUDIO_FILE_DOCUMENT_DOCX
        const val DOCX = 0x41
        const val PREVIEW = "Preview/PrvText.txt"
        val SECTION = Regex("""Contents/section(\d+)\.xml""")
    }
}
