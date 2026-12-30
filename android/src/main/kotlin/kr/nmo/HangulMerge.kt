package kr.nmo

import java.io.StringReader
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/*
 * 고친 글을 원본 한글 문서(HWPX)의 제자리에 넣는 계산. 안드로이드 부품을 쓰지 않아 PC 에서도 시험한다.
 *
 * 문서를 연 직후 편집기가 내보낸 DOCX 와 지금 내보낸 DOCX 를 자리(표·줄·칸·문단)끼리 견준다.
 * 자리나 모양이 하나라도 달라졌으면 저장하지 않는다. 문단 수만 세면 표의 값이 밀려도 알 수 없다.
 */

/** 저장을 거절한 까닭. [code] 는 화면의 안내 문구를 고르는 데 쓴다. */
class Refused(val code: Int, message: String) : Exception(message) {
    companion object {
        /** 줄·표의 짜임이 바뀜 */
        const val STRUCTURE = -701
        /** 글자 모양이나 문단 모양이 바뀜 */
        const val LOOK = -702
        /** 그림·메모·머리말·각주처럼 글이 아닌 것이 바뀜 */
        const val OBJECT = -703
        /** 고친 글의 제자리를 확인하지 못함 */
        const val UNSURE = -704
        val CODES = STRUCTURE downTo UNSURE
    }
}

object Xml {
    fun parse(source: String): Element {
        val xml = source.removePrefix("\uFEFF")
        require(xml.length < 48 * 1024 * 1024) { "너무 큰 본문" }
        require(!xml.contains("<!DOCTYPE", true)) { "DOCTYPE" }
        return DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }.parse(InputSource(StringReader(xml))).documentElement
    }

    fun escape(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")
    fun unescape(t: String) = if ('&' !in t) t else ENTITY.replace(t) {
        when (val k = it.groupValues[1]) {
            "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
            else -> String(Character.toChars(if (k[1] == 'x') k.substring(2).toInt(16) else k.substring(1).toInt()))
        }
    }
}

/**
 * DOCX 의 한 자리. [at] 은 "t2/r1/c3/p0" 처럼 표·줄·칸까지 적은 이름, [para] 는 그 자리의 모양이다.
 * 문단이면 [text] 의 글자마다 [marks] 에 글자 모양이 있다. 글이 아닌 것은 [OBJ] 한 글자로 선다.
 */
class Slot(val at: String, val isParagraph: Boolean, val para: String, val text: String, val marks: List<String>, val emptyMarks: Set<String>) {
    /** 글이 아닌 것을 뺀 글 */
    val plain: String by lazy { text.replace(OBJ.toString(), "") }

    companion object { const val OBJ = '\uFFFC' }
}

/** 편집기가 내보낸 DOCX 하나: 본문의 자리들과 나머지 부분(머리말·각주·메모·모양 정의)의 요약. */
class DocxView(val slots: List<Slot>, val others: List<String>) {

    /** 글이 있는 자리의 글만. 다른 변환기가 만든 DOCX 와 견줄 때 쓴다. */
    val paragraphs: List<Slot> get() = slots.filter { it.isParagraph }

    companion object {
        private val OTHER_PART = Regex("""word/(header|footer|footnotes|endnotes|comments)\d*\.xml""")

        fun read(zip: ZipFile): DocxView {
            fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes().toString(Charsets.UTF_8) } }
            // 그림은 관계 번호가 아니라 알맹이(CRC)로, 링크는 주소로 견준다
            val pictures = HashMap<String, String>()
            text("word/_rels/document.xml.rels")?.let { rels ->
                for (r in children(Xml.parse(rels))) {
                    val target = r.getAttribute("Target")
                    val crc = zip.getEntry("word/$target")?.takeIf { "media/" in target }?.crc
                    pictures[r.getAttribute("Id")] = if (r.getAttribute("TargetMode") == "External") target else crc?.toString(16) ?: target.substringAfterLast('/').trimEnd { it.isDigit() || it == '.' }
                }
            }
            val body = settleFields(Xml.parse(requireNotNull(text("word/document.xml")) { "본문 없음" }))
            val walker = Walker(pictures)
            walker.container(children(body).first { it.localName == "body" }, "")
            val others = zip.entries().asSequence().map { it.name }.filter { OTHER_PART.matches(it) }.sorted().map { name ->
                OTHER_PART.matchEntire(name)!!.groupValues[1] + ":" + signature(settleFields(Xml.parse(text(name)!!)), emptyMap())
            }.toList().sorted()
            return DocxView(walker.slots, others)
        }

        private fun children(e: Element): List<Element> {
            val list = ArrayList<Element>()
            var n: Node? = e.firstChild
            while (n != null) { if (n is Element) list += n; n = n.nextSibling }
            return list
        }

        // 쪽 번호·쪽 수처럼 화면 배치에 따라 저절로 바뀌는 칸. 사람이 고친 것이 아니므로 값은 비워 두고 견준다
        private val LAYOUT_FIELD = Regex("""\s*(PAGE|NUMPAGES|SECTIONPAGES|SECTION|PAGEREF)\b.*""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        private fun settleFields(root: Element): Element {
            class Field(val code: StringBuilder = StringBuilder(), var result: Boolean = false)
            val open = ArrayList<Field>()
            fun walk(e: Element, clear: Boolean) {
                var wipe = clear
                when (e.localName) {
                    "fldSimple" -> if (LAYOUT_FIELD.matches(e.getAttributeNS(e.namespaceURI, "instr"))) wipe = true
                    "fldChar" -> when (e.getAttributeNS(e.namespaceURI, "fldCharType")) {
                        "begin" -> open += Field()
                        "separate" -> open.lastOrNull()?.result = true
                        "end" -> open.removeLastOrNull()
                    }
                    "instrText" -> open.lastOrNull()?.code?.append(e.textContent)
                    "t" -> if (wipe || open.any { it.result && LAYOUT_FIELD.matches(it.code) }) e.textContent = ""
                }
                children(e).forEach { walk(it, wipe) }
            }
            walk(root, false)
            return root
        }

        // 내보낼 때마다 달라질 수 있거나 눈에 보이지 않는 것
        private val SKIP_ELEMENTS = setOf("Fallback", "txbxContent", "proofErr", "lastRenderedPageBreak", "lang", "noProof", "bookmarkEnd")
        private val SKIP_ATTRIBUTES = setOf("id", "paraId", "textId", "anchorId", "editId", "spid", "hint", "relativeHeight")

        /** 요소의 모양을 한 줄로: 이름·속성·자식. 번호처럼 뜻이 없는 것은 뺀다. */
        private fun signature(e: Element, pictures: Map<String, String>, skip: Set<String> = emptySet()): String {
            val b = StringBuilder()
            fun put(x: Element) {
                b.append('<').append(x.localName)
                val a = x.attributes
                (0 until a.length).map { a.item(it) }.filter { !it.nodeName.startsWith("xmlns") }.mapNotNull { n ->
                    val name = n.localName ?: n.nodeName
                    when {
                        n.namespaceURI?.endsWith("/relationships") == true -> name + "=" + (pictures[n.nodeValue] ?: "")
                        name in SKIP_ATTRIBUTES || name.startsWith("rsid") -> null
                        else -> name + "=" + n.nodeValue
                    }
                }.sorted().forEach { b.append(' ').append(it) }
                b.append('>')
                var n: Node? = x.firstChild
                while (n != null) {
                    if (n is Element) { if (n.localName !in SKIP_ELEMENTS && n.localName !in skip) put(n) }
                    else if (n.nodeType == Node.TEXT_NODE && !n.nodeValue.isNullOrBlank()) b.append(Xml.escape(n.nodeValue))
                    n = n.nextSibling
                }
                b.append("</>")
            }
            put(e)
            // 비어 있는 꾸밈은 없는 것과 같다
            return b.toString().replace("<rPr></>", "")
        }

        private class Walker(val pictures: Map<String, String>) {
            val slots = ArrayList<Slot>()
            private val interned = HashMap<String, String>()
            private fun sig(e: Element, skip: Set<String> = emptySet()) = signature(e, pictures, skip).let { interned.getOrPut(it) { it } }
            private fun frame(at: String, look: String) { slots += Slot(at, false, look, "", emptyList(), emptySet()) }

            fun container(e: Element, at: String) {
                var i = 0
                for (c in children(e)) {
                    when (c.localName) {
                        "p" -> paragraph(c, "$at/p${i++}")
                        "tbl" -> table(c, "$at/t${i++}")
                        "sdt" -> {
                            val here = "$at/s${i++}"
                            frame(here, children(c).filter { it.localName == "sdtPr" }.joinToString("") { sig(it) })
                            children(c).filter { it.localName == "sdtContent" }.forEach { container(it, here) }
                        }
                        "tcPr", "bookmarkStart", "bookmarkEnd", "proofErr" -> Unit
                        else -> frame("$at/x${i++}", sig(c))
                    }
                }
            }

            private fun table(t: Element, at: String) {
                val all = children(t)
                frame(at, all.filter { it.localName == "tblPr" || it.localName == "tblGrid" }.joinToString("") { sig(it) })
                all.filter { it.localName != "tblPr" && it.localName != "tblGrid" }.forEachIndexed { r, row ->
                    if (row.localName != "tr") { frame("$at/x$r", sig(row)); return@forEachIndexed }
                    val cells = children(row)
                    frame("$at/r$r", cells.filter { it.localName != "tc" }.joinToString("") { sig(it) })
                    cells.filter { it.localName == "tc" }.forEachIndexed { k, cell ->
                        frame("$at/r$r/c$k", children(cell).filter { it.localName == "tcPr" }.joinToString("") { sig(it) })
                        container(cell, "$at/r$r/c$k")
                    }
                }
            }

            private fun paragraph(p: Element, at: String) {
                val text = StringBuilder()
                val marks = ArrayList<String>()
                val empties = LinkedHashSet<String>()
                val boxes = ArrayList<Element>()
                fun add(c: Char, mark: String) { text.append(c); marks += mark }
                fun findBoxes(e: Element) {
                    for (c in children(e)) when (c.localName) {
                        "Fallback" -> Unit              // 같은 글상자의 옛 형식 사본: 두 번 읽지 않는다
                        "txbxContent" -> boxes += c
                        else -> findBoxes(c)
                    }
                }
                fun run(r: Element, prefix: String) {
                    val mark = (prefix + (children(r).firstOrNull { it.localName == "rPr" }?.let { sig(it) } ?: "")).let { interned.getOrPut(it) { it } }
                    var any = false
                    for (c in children(r)) {
                        if (c.localName == "rPr" || c.localName == "lastRenderedPageBreak") continue
                        any = true
                        when (c.localName) {
                            "t", "delText" -> c.textContent.forEach { add(it, mark) }
                            "tab" -> add('\t', mark)
                            "cr" -> add('\n', mark)
                            "br" -> add(when (c.getAttributeNS(c.namespaceURI, "type")) { "page" -> '\u000C'; "column" -> '\u000B'; else -> '\n' }, mark)
                            "noBreakHyphen" -> add('\u2011', mark)
                            "softHyphen" -> add('\u00AD', mark)
                            else -> { add(Slot.OBJ, sig(c)); findBoxes(c) }
                        }
                    }
                    if (!any) empties += mark
                }
                fun inline(e: Element, prefix: String) {
                    for (c in children(e)) when (c.localName) {
                        "pPr", "proofErr", "bookmarkEnd" -> Unit
                        "r" -> run(c, prefix)
                        "hyperlink", "ins", "del", "moveFrom", "moveTo", "fldSimple", "smartTag" ->
                            inline(c, prefix + "[" + c.localName + attributes(c) + "]")
                        "sdt" -> children(c).filter { it.localName == "sdtContent" }.forEach { inline(it, prefix + "[sdt]") }
                        else -> { add(Slot.OBJ, sig(c)); findBoxes(c) }
                    }
                }
                val pPr = children(p).firstOrNull { it.localName == "pPr" }
                pPr?.let { q -> children(q).firstOrNull { it.localName == "rPr" }?.let { empties += sig(it) } }
                inline(p, "")
                slots += Slot(at, true, pPr?.let { sig(it, setOf("rPr")) } ?: "", text.toString(), marks, empties)
                boxes.forEachIndexed { i, b -> container(b, "$at/b$i") }
            }

            // 링크는 주소까지, 변경 추적은 사람·때를 빼고 종류만 본다
            private fun attributes(e: Element) = (0 until e.attributes.length).map { e.attributes.item(it) }.mapNotNull {
                when {
                    it.namespaceURI?.endsWith("/relationships") == true -> "->" + (pictures[it.nodeValue] ?: "")
                    it.localName == "anchor" || it.localName == "instr" -> it.localName + "=" + it.nodeValue
                    else -> null
                }
            }.sorted().joinToString("") { " $it" }
        }
    }
}

/** 한 자리에서 바뀐 곳: 원래 글의 [from] 부터 [to] 앞까지를 [text] 로. */
class Hunk(val from: Int, val to: Int, val text: String, val mark: String)
class Change(val slot: Int, val hunks: List<Hunk>)

object Compare {
    /** 처음과 지금을 자리끼리 견줘 글이 바뀐 곳만 돌려준다. 글 말고 다른 것이 바뀌었으면 거절한다. */
    fun changes(old: DocxView, now: DocxView): List<Change> {
        if (old.slots.size != now.slots.size || old.slots.indices.any { old.slots[it].at != now.slots[it].at }) {
            throw Refused(Refused.STRUCTURE, "자리 ${old.slots.size}→${now.slots.size}")
        }
        if (old.others != now.others) throw Refused(Refused.OBJECT, "머리말·각주·메모")
        val changes = ArrayList<Change>()
        for (i in old.slots.indices) {
            val a = old.slots[i]
            val b = now.slots[i]
            if (a.para != b.para) throw Refused(Refused.LOOK, "모양 ${a.at}: ${difference(a.para, b.para)}")
            if (a.text == b.text) {
                if (a.marks != b.marks) throw Refused(Refused.LOOK, "글자 모양 ${a.at}")
                continue
            }
            changes += Change(i, hunks(a, b))
        }
        return changes
    }

    private fun difference(a: String, b: String): String {
        val p = a.commonPrefixWith(b).length
        return a.substring(maxOf(0, p - 30), minOf(a.length, p + 40)) + " → " + b.substring(maxOf(0, p - 30), minOf(b.length, p + 40))
    }

    private fun hunks(a: Slot, b: Slot): List<Hunk> {
        fun same(i: Int, j: Int) = a.text[i] == b.text[j] && a.marks[i] == b.marks[j]
        val n = a.text.length
        val m = b.text.length
        var p = 0
        while (p < n && p < m && same(p, p)) p++
        var s = 0
        while (s < n - p && s < m - p && same(n - 1 - s, m - 1 - s)) s++
        val list = ArrayList<Hunk>()
        fun hunk(from: Int, to: Int, start: Int, end: Int) {
            if (from == to && start == end) return
            val inserted = b.text.substring(start, end)
            val removed = a.text.substring(from, to)
            if (Slot.OBJ in inserted || Slot.OBJ in removed) throw Refused(Refused.OBJECT, "글이 아닌 것 ${a.at}")
            if ((inserted + removed).any { it < ' ' }) throw Refused(Refused.STRUCTURE, "줄바꿈·탭 ${a.at}")
            val marks = b.marks.subList(start, end).toSet()
            if (marks.size > 1) throw Refused(Refused.LOOK, "넣은 글의 모양이 여럿 ${a.at}")
            val mark = marks.firstOrNull() ?: ""
            // 넣은 글은 바로 옆 글(빈 문단이면 그 문단)과 모양이 같아야 원본의 모양을 그대로 쓸 수 있다
            val near = a.marks.subList(maxOf(0, from - 1), minOf(n, to + 1)).toSet()
            val letters = a.text.any { it != Slot.OBJ }
            if (inserted.isNotEmpty() && if (letters) mark !in near else a.emptyMarks.isNotEmpty() && mark !in a.emptyMarks) {
                throw Refused(Refused.LOOK, "넣은 글의 모양이 다름 ${a.at}")
            }
            list += Hunk(from, to, inserted, mark)
        }
        val x = n - p - s
        val y = m - p - s
        if (x == 0 || y == 0 || x.toLong() * y > 4_000_000) {
            hunk(p, p + x, p, p + y)
            return list
        }
        // 한 문단에서 여러 군데를 고친 때: 가장 긴 같은 줄기를 남기고 다른 곳만
        val t = Array(x + 1) { IntArray(y + 1) }
        for (i in x - 1 downTo 0) for (j in y - 1 downTo 0) t[i][j] = if (same(p + i, p + j)) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
        var i = 0
        var j = 0
        var i0 = 0
        var j0 = 0
        while (i < x && j < y) {
            if (same(p + i, p + j) && t[i][j] == t[i + 1][j + 1] + 1) {
                hunk(p + i0, p + i, p + j0, p + j)
                i++; j++
                i0 = i; j0 = j
            } else if (t[i + 1][j] >= t[i][j + 1]) i++ else j++
        }
        hunk(p + i0, p + x, p + j0, p + y)
        return list
    }

    /** 다른 변환기가 만든 DOCX 와 글이 같은지 볼 때의 글: 줄바꿈 종류와 특수 빈칸은 가리지 않는다. */
    fun loose(t: String) = buildString(t.length) {
        for (c in t) when (c) {
            Slot.OBJ, '\u000C', '\u000B', '\u00AD' -> Unit
            '\u00A0', '\u3000', '\u2002', '\u2003', '\u2009' -> append(' ')
            '\u2011' -> append('-')
            else -> append(c)
        }
    }

    /**
     * 저장본을 변환기로 다시 읽은 것이 지금 화면의 글과 같은지. [base] 는 원본, [after] 는 저장본을 읽은 것이다.
     * 원본끼리 자리가 맞을 때만 판정할 수 있다. 맞지 않으면 글이 있는 문단만 차례대로 견준다.
     */
    fun verify(base: DocxView, after: DocxView, old: DocxView, now: DocxView, changes: List<Change>) {
        fun texts(d: DocxView) = d.paragraphs.map { loose(it.text) }
        val b = texts(base)
        val a = texts(after)
        val o = texts(old)
        val n = texts(now)
        if (base.slots.size != after.slots.size || base.slots.indices.any { base.slots[it].at != after.slots[it].at }) {
            throw Refused(Refused.UNSURE, "저장본의 짜임이 원본과 다름")
        }
        if (b == o) {
            if (a != n) throw Refused(Refused.UNSURE, "저장본의 글이 화면과 다름 " + firstDifference(a, n))
            return
        }
        val filled = changes.any { old.slots[it.slot].plain.isBlank() || now.slots[it.slot].plain.isBlank() }
        fun solid(l: List<String>) = l.filter { it.isNotBlank() }
        if (filled || solid(b) != solid(o)) throw Refused(Refused.UNSURE, "원본끼리 자리가 맞지 않음 " + firstDifference(solid(b), solid(o)))
        if (solid(a) != solid(n)) throw Refused(Refused.UNSURE, "저장본의 글이 화면과 다름 " + firstDifference(solid(a), solid(n)))
    }

    private fun firstDifference(x: List<String>, y: List<String>): String {
        val i = (0 until minOf(x.size, y.size)).firstOrNull { x[it] != y[it] } ?: minOf(x.size, y.size)
        return "#$i/${x.size}/${y.size} '${x.getOrNull(i)?.take(30)}' '${y.getOrNull(i)?.take(30)}'"
    }
}

/** 한글 문서의 구역 하나(section0.xml …). 원본 글자 그대로 두고 바뀐 조각만 갈아 끼운다. */
class HwpxSection(val name: String, val raw: String) {

    /** hp:t 안에서 이어진 글자 한 조각: 문단 글의 [at] 부터, 원본의 [start]..[end] */
    class Piece(val at: Int, val text: String, val start: Int, val end: Int)

    class Paragraph(val section: HwpxSection, val aside: Boolean, val caption: Boolean) {
        val text = StringBuilder()
        val pieces = ArrayList<Piece>()
        var hasTable = false
        /** 글이 없는 문단에 글을 넣을 자리: 원본의 범위와 앞뒤에 둘 태그 */
        var opening: Triple<IntRange, String, String>? = null
        val plain get() = text.toString()
        // 표만 든 문단은 DOCX 에서 표 자체가 된다
        val isShell get() = hasTable && text.isEmpty()
    }

    val paragraphs = ArrayList<Paragraph>()
    private val layouts = ArrayList<IntRange>()

    init {
        require("<!--" !in raw && "<![CDATA[" !in raw) { "주석이 든 본문" }
        val names = ArrayList<String>()
        val open = ArrayList<Paragraph>()
        var layoutStart = -1
        var last = 0
        for (m in TAG.findAll(raw)) {
            val closing = m.groupValues[1].isNotEmpty()
            val full = m.groupValues[2]
            val local = full.substringAfter(':')
            val single = m.groupValues[4].isNotEmpty()
            val p = open.lastOrNull()
            // 글: hp:t 바로 안의 글자만
            if (names.lastOrNull() == "t" && p != null && (m.range.first > last || (closing && raw[last - 1] == '>' && p.pieces.none { it.end == last }))) {
                val text = Xml.unescape(raw.substring(last, m.range.first))
                p.pieces += Piece(p.text.length, text, last, m.range.first)
                p.text.append(text)
            }
            last = m.range.last + 1
            if (closing) {
                require(names.isNotEmpty() && names.removeAt(names.size - 1) == local) { "태그 짝" }
                if (local == "p") open.removeAt(open.size - 1)
                if (local == "linesegarray" && layoutStart >= 0) { layouts += layoutStart..m.range.last; layoutStart = -1 }
                continue
            }
            when {
                local == "p" -> {
                    val aside = names.any { it in ASIDE }
                    val q = Paragraph(this, aside, "caption" in names)
                    paragraphs += q
                    if (!single) open += q
                }
                names.lastOrNull() == "t" && p != null -> when (local) {
                    "lineBreak" -> p.text.append('\n')
                    "tab" -> p.text.append('\t')
                    "nbSpace" -> p.text.append('\u00A0')
                    "fwSpace" -> p.text.append('\u3000')
                    "hyphen" -> p.text.append('-')
                }
                local == "tbl" && p != null -> p.hasTable = true
                local == "t" && single && p != null && p.opening == null -> {
                    val head = m.value.dropLast(1).trimEnd().removeSuffix("/").trimEnd()
                    p.opening = Triple(m.range, "$head>", "</$full>")
                }
                local == "run" && single && p != null && p.opening == null -> {
                    val head = m.value.dropLast(1).trimEnd().removeSuffix("/").trimEnd()
                    val t = full.removeSuffix("run") + "t"
                    p.opening = Triple(m.range, "$head><$t>", "</$t></$full>")
                }
                local == "linesegarray" -> if (single) layouts += m.range else layoutStart = m.range.first
            }
            if (!single) names += local
        }
        require(names.isEmpty()) { "닫히지 않은 태그" }
    }

    /** 바꾼 본문. 줄 배치 정보는 지운다: 한글이 열 때 다시 계산하며, 남기면 고친 글과 어긋난다. */
    fun rewrite(edits: List<Pair<IntRange, String>>): String {
        val b = StringBuilder(raw)
        val all = edits + layouts.map { it to "" }
        for ((range, text) in all.sortedByDescending { it.first.first }) b.replace(range.first, range.last + 1, text)
        return b.toString()
    }

    private companion object {
        val TAG = Regex("""<(/?)([A-Za-z_][\w:.\-]*)((?:\s+[\w:.\-]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(/?)>""")
        val ASIDE = setOf("header", "footer", "footNote", "endNote", "hiddenComment", "memo")
    }
}

object HwpxMerge {
    /** 바뀐 글을 원본 구역들에 넣어 구역 이름 → 새 본문으로 돌려준다. */
    fun apply(sections: List<HwpxSection>, old: DocxView, changes: List<Change>): Map<String, String> {
        val paragraphs = sections.flatMap { it.paragraphs }.filter { !it.aside && !it.isShell }
        val slots = old.slots.indices.filter { old.slots[it].isParagraph }
        // 표·그림의 제목은 변환기가 빼고 읽을 때가 있다
        val match = align(slots.map { Compare.loose(old.slots[it].text) }, paragraphs.map { Compare.loose(it.plain) }, paragraphs.map { it.caption })
        val edits = HashMap<HwpxSection, ArrayList<Pair<IntRange, String>>>()
        for (change in changes) {
            val slot = old.slots[change.slot]
            val k = match[slots.indexOf(change.slot)]
            if (k < 0) throw Refused(Refused.UNSURE, "원본에서 자리를 찾지 못함 ${slot.at}")
            val p = paragraphs[k]
            edits.getOrPut(p.section) { ArrayList() } += edit(slot, p, change.hunks)
        }
        return edits.entries.associate { (section, list) -> section.name to section.rewrite(list) }
    }

    private fun edit(slot: Slot, p: HwpxSection.Paragraph, hunks: List<Hunk>): List<Pair<IntRange, String>> {
        // DOCX 의 글 자리 → 원본 문단의 글 자리. 글자 수가 다르면(특수 문자 처리 차이) 손대지 않는다
        val place = IntArray(slot.text.length + 1)
        var n = 0
        for (i in slot.text.indices) { place[i] = n; if (slot.text[i] !in IGNORED) n++ }
        place[slot.text.length] = n
        if (n != p.text.length) throw Refused(Refused.UNSURE, "글자 수가 다름 ${slot.at} $n/${p.text.length}")
        if (n == 0 && p.pieces.isEmpty()) {
            val (range, before, after) = p.opening ?: throw Refused(Refused.UNSURE, "빈 문단에 글 자리가 없음 ${slot.at}")
            return listOf(range to before + Xml.escape(hunks.joinToString("") { it.text }) + after)
        }
        val now = p.pieces.map { StringBuilder(it.text) }
        for (h in hunks.sortedByDescending { it.from }) {
            val from = place[h.from]
            val to = place[h.to]
            fun pieceOf(c: Int) = p.pieces.indexOfFirst { c >= it.at && c < it.at + it.text.length }
            for (c in from until to) if (pieceOf(c) < 0) throw Refused(Refused.UNSURE, "지울 글이 조각 밖 ${slot.at}")
            // 넣을 조각: 모양이 같은 지운 글 → 앞 글 → 뒤 글
            var target = -1
            var offset = 0
            if (h.text.isNotEmpty()) {
                val same = (h.from until h.to).firstOrNull { slot.marks[it] == h.mark }
                val previous = (h.from - 1).takeIf { it >= 0 && slot.marks[it] == h.mark && slot.text[it] !in IGNORED }
                val next = h.to.takeIf { it < slot.text.length && slot.marks[it] == h.mark && slot.text[it] !in IGNORED }
                val anchor = same ?: previous ?: next
                if (anchor != null) {
                    target = pieceOf(place[anchor])
                    if (target >= 0) offset = (if (anchor == previous) place[anchor] + 1 else place[anchor]) - p.pieces[target].at
                } else if (n == 0) target = 0
                if (target < 0) throw Refused(Refused.UNSURE, "넣을 조각이 없음 ${slot.at}")
            }
            // 뒤 조각부터 지우고, 넣을 조각에는 지운 뒤에 넣는다
            for (i in p.pieces.indices.reversed()) {
                val piece = p.pieces[i]
                val s = maxOf(from, piece.at) - piece.at
                val e = minOf(to, piece.at + piece.text.length) - piece.at
                if (s < e) now[i].delete(s, e)
                if (i == target) now[i].insert(if (offset > s && s < e) s else minOf(offset, now[i].length), h.text)
            }
        }
        return p.pieces.indices.filter { now[it].toString() != p.pieces[it].text }
            .map { IntRange(p.pieces[it].start, p.pieces[it].end - 1) to Xml.escape(now[it].toString()) }
    }

    private const val IGNORED = "\uFFFC\u000C\u000B\u00AD"

    /** [a] 의 각 문단에 짝지은 [b] 의 번호(없으면 -1). 확실한 순서대로 시도하고, 맞았는지는 저장본을 다시 읽어 확인한다. */
    fun align(a: List<String>, b: List<String>, captions: List<Boolean> = b.map { false }): IntArray {
        inOrder(a, b)?.let { return it }
        val body = b.indices.filter { !captions[it] }
        if (body.size < b.size) inOrder(a, body.map { b[it] })?.let { m -> return IntArray(a.size) { i -> if (m[i] < 0) -1 else body[m[i]] } }
        // 순서가 다른 문서: 같은 글이 양쪽에 같은 수만큼 있을 때만
        val r = IntArray(a.size) { -1 }
        val left = a.indices.filter { a[it].isNotBlank() }.groupBy { a[it] }
        val right = b.indices.filter { b[it].isNotBlank() }.groupBy { b[it] }
        for ((text, i) in left) right[text]?.takeIf { it.size == i.size }?.let { j -> for (k in i.indices) r[i[k]] = j[k] }
        return r
    }

    /** 글이 있는 문단들이 차례대로 똑같을 때의 짝. 아니면 null. */
    private fun inOrder(a: List<String>, b: List<String>): IntArray? {
        if (a == b) return IntArray(a.size) { it }
        val r = IntArray(a.size) { -1 }
        val x = a.indices.filter { a[it].isNotBlank() }
        val y = b.indices.filter { b[it].isNotBlank() }
        if (x.size != y.size || x.indices.any { a[x[it]] != b[y[it]] }) return null
        for (i in x.indices) r[x[i]] = y[i]
        // 글이 있는 두 문단 사이의 빈 문단은 개수가 같을 때만 차례로 짝짓는다
        for (i in 0..x.size) {
            val ga = ((if (i == 0) -1 else x[i - 1]) + 1 until (if (i == x.size) a.size else x[i])).toList()
            val gb = ((if (i == 0) -1 else y[i - 1]) + 1 until (if (i == y.size) b.size else y[i])).toList()
            if (ga.size == gb.size) for (j in ga.indices) r[ga[j]] = gb[j]
        }
        return r
    }
}
