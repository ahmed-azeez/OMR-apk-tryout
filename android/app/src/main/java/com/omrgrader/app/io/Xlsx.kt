package com.omrgrader.app.io

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Minimal dependency-free .xlsx writer and reader (first sheet), plus CSV. */
object Xlsx {
    class Sheet(val name: String, val rows: List<List<Any?>>, val rtl: Boolean = false)

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").filter { it == '\t' || it == '\n' || it >= ' ' }

    private fun colName(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) { val r = (n - 1) % 26; sb.insert(0, 'A' + r); n = (n - 1) / 26 }
        return sb.toString()
    }

    fun write(sheets: List<Sheet>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            fun put(name: String, text: String) {
                z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
            put("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
                sheets.indices.forEach { append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""") }
                append("</Types>")
            })
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                sheets.forEachIndexed { i, s -> append("""<sheet name="${esc(s.name.take(31))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets></workbook>")
            })
            put("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                sheets.indices.forEach { append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""") }
                append("""<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            })
            put("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="2"><xf/><xf fontId="1" applyFont="1"/></cellXfs></styleSheet>""")
            sheets.forEachIndexed { si, s ->
                put("xl/worksheets/sheet${si + 1}.xml", buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
                    append("""<sheetViews><sheetView workbookViewId="0"${if (s.rtl) " rightToLeft=\"1\"" else ""}><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><sheetData>""")
                    s.rows.forEachIndexed { ri, row ->
                        append("<row r=\"${ri + 1}\">")
                        row.forEachIndexed { ci, v ->
                            val ref = colName(ci) + (ri + 1)
                            val st = if (ri == 0) " s=\"1\"" else ""
                            when (v) {
                                null -> {}
                                is Number -> {
                                    val d = v.toDouble()
                                    if (!d.isNaN() && !d.isInfinite()) append("<c r=\"$ref\"$st><v>$d</v></c>")
                                }
                                else -> append("<c r=\"$ref\" t=\"inlineStr\"$st><is><t xml:space=\"preserve\">${esc(v.toString())}</t></is></c>")
                            }
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                })
            }
        }
    }

    // ---------------- reading ----------------
    fun read(input: InputStream, fileName: String): List<List<String>> {
        val bytes = input.readBytes()
        val isZip = bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        return if (isZip) readXlsx(bytes) else readCsv(String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"))
    }

    private fun readXlsx(bytes: ByteArray): List<List<String>> {
        val files = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet") || e.name == "xl/workbook.xml")
                    files[e.name] = z.readBytes()
                e = z.nextEntry
            }
        }
        val shared = mutableListOf<String>()
        files["xl/sharedStrings.xml"]?.let { b ->
            val p = parser(b)
            var cur: StringBuilder? = null
            var inT = false
            while (p.next() != XmlPullParser.END_DOCUMENT) {
                when (p.eventType) {
                    XmlPullParser.START_TAG -> when (p.name) { "si" -> cur = StringBuilder(); "t" -> inT = true }
                    XmlPullParser.END_TAG -> when (p.name) { "si" -> { shared.add(cur.toString()); cur = null }; "t" -> inT = false }
                    XmlPullParser.TEXT -> if (inT) cur?.append(p.text)
                }
            }
        }
        val sheetName = files.keys.filter { it.startsWith("xl/worksheets/sheet") }.minByOrNull {
            it.removePrefix("xl/worksheets/sheet").removeSuffix(".xml").toIntOrNull() ?: 999
        } ?: return emptyList()
        val p = parser(files[sheetName]!!)
        val rows = sortedMapOf<Int, MutableMap<Int, String>>()
        var rowIdx = 0
        var col = 0
        var type = ""
        var inV = false
        val sb = StringBuilder()
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> rowIdx = (p.getAttributeValue(null, "r")?.toIntOrNull() ?: (rowIdx + 1))
                    "c" -> {
                        val r = p.getAttributeValue(null, "r") ?: ""
                        col = colIndex(r.takeWhile { it.isLetter() })
                        type = p.getAttributeValue(null, "t") ?: ""
                        sb.setLength(0)
                    }
                    "v", "t" -> inV = true
                }
                XmlPullParser.TEXT -> if (inV) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "v", "t" -> inV = false
                    "c" -> {
                        var v = sb.toString()
                        if (type == "s") v = shared.getOrElse(v.trim().toIntOrNull() ?: -1) { "" }
                        else if (type != "inlineStr" && type != "str" && v.endsWith(".0")) v = v.removeSuffix(".0")
                        rows.getOrPut(rowIdx) { mutableMapOf() }[col] = v.trim()
                    }
                }
            }
        }
        return rows.values.map { m -> val mx = m.keys.maxOrNull() ?: -1; List(mx + 1) { m[it] ?: "" } }
    }

    private fun parser(b: ByteArray): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(ByteArrayInputStream(b), "UTF-8")
    }

    private fun colIndex(letters: String): Int {
        var n = 0
        for (ch in letters.uppercase()) n = n * 26 + (ch - 'A' + 1)
        return n - 1
    }

    private fun readCsv(text: String): List<List<String>> {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val sep = listOf(',', ';', '\t').maxBy { c -> lines[0].count { it == c } }
        return lines.map { line ->
            val out = mutableListOf<String>()
            val sb = StringBuilder()
            var q = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                when {
                    ch == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                    ch == '"' -> q = !q
                    ch == sep && !q -> { out.add(sb.toString().trim()); sb.setLength(0) }
                    else -> sb.append(ch)
                }
                i++
            }
            out.add(sb.toString().trim())
            out
        }
    }
}
