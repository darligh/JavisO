package com.example.agent

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Environment
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object FileMaker {
    fun outDir(ctx: Context): File {
        val d = File(Environment.getExternalStorageDirectory(), "Documents/PhoneAgent")
        return if ((d.exists() || d.mkdirs()) && d.canWrite()) d else (ctx.getExternalFilesDir(null) ?: ctx.filesDir)
    }

    fun create(ctx: Context, name: String, content: String): String {
        val f = File(outDir(ctx), name.substringAfterLast('/'))
        when (f.extension.lowercase()) {
            "pdf" -> pdf(f, content)
            "docx" -> docx(f, content)
            "xlsx" -> xlsx(f, content)
            else -> f.writeText(content)
        }
        return "[[FILE]]${f.absolutePath}\n생성됨: ${f.absolutePath} (${f.length()} bytes)"
    }

    private fun clean(l: String): Pair<String, String> {
        var t = l; var kind = "p"
        if (t.startsWith("#")) { t = t.trimStart('#').trim(); kind = "h" }
        else if (t.startsWith("- ") || t.startsWith("* ")) t = "• " + t.substring(2)
        return Pair(t.replace("**", "").replace("`", ""), kind)
    }

    private fun pdf(f: File, text: String) {
        val doc = PdfDocument()
        val w = 595; val h = 842; val m = 40
        val body = TextPaint().apply { textSize = 11f; isAntiAlias = true; color = Color.BLACK }
        val head = TextPaint(body).apply { textSize = 16f; isFakeBoldText = true }
        var no = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, no).create())
        var y = m.toFloat()
        for (line in text.split("\n")) {
            val (t0, kind) = clean(line)
            val t = t0.ifEmpty { " " }
            val layout = StaticLayout.Builder.obtain(t, 0, t.length, if (kind == "h") head else body, w - 2 * m)
                .setLineSpacing(2f, 1f).build()
            if (y + layout.height > h - m) {
                doc.finishPage(page); no++
                page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, no).create()); y = m.toFloat()
            }
            page.canvas.save(); page.canvas.translate(m.toFloat(), y); layout.draw(page.canvas); page.canvas.restore()
            y += layout.height + 4
        }
        doc.finishPage(page)
        FileOutputStream(f).use { doc.writeTo(it) }
        doc.close()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun zip(f: File, m: Map<String, String>) {
        ZipOutputStream(FileOutputStream(f)).use { z ->
            m.forEach { (k, v) -> z.putNextEntry(ZipEntry(k)); z.write(v.toByteArray()); z.closeEntry() }
        }
    }

    private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
    private const val CT = "http://schemas.openxmlformats.org/package/2006/content-types"
    private const val RL = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val OD = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    private fun docx(f: File, text: String) {
        val sb = StringBuilder()
        for (line in text.split("\n")) {
            val (t, kind) = clean(line)
            val rpr = if (kind == "h") "<w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr>" else "<w:rPr><w:sz w:val=\"22\"/></w:rPr>"
            sb.append("<w:p><w:r>$rpr<w:t xml:space=\"preserve\">${esc(t)}</w:t></w:r></w:p>")
        }
        zip(f, linkedMapOf(
            "[Content_Types].xml" to "$XML<Types xmlns=\"$CT\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
            "_rels/.rels" to "$XML<Relationships xmlns=\"$RL\"><Relationship Id=\"rId1\" Type=\"$OD/officeDocument\" Target=\"word/document.xml\"/></Relationships>",
            "word/document.xml" to "$XML<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$sb</w:body></w:document>"
        ))
    }

    private fun csv(line: String): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder(); var q = false; var i = 0
        while (i < line.length) {
            val c = line[i]
            if (q) { if (c == '"') { if (i + 1 < line.length && line[i + 1] == '"') { cur.append('"'); i++ } else q = false } else cur.append(c) }
            else if (c == '"') q = true
            else if (c == ',') { out.add(cur.toString()); cur.clear() }
            else cur.append(c)
            i++
        }
        out.add(cur.toString()); return out
    }

    private fun col(i: Int): String { var n = i; var s = ""; while (n >= 0) { s = ('A' + n % 26) + s; n = n / 26 - 1 }; return s }

    private fun xlsx(f: File, text: String) {
        val num = Regex("^-?(0|[1-9]\\d*)(\\.\\d+)?$")
        val rows = StringBuilder()
        text.split("\n").filter { it.isNotBlank() }.forEachIndexed { r, line ->
            rows.append("<row r=\"${r + 1}\">")
            csv(line).forEachIndexed { c, v ->
                val ref = col(c) + (r + 1)
                rows.append(
                    when {
                        v.startsWith("=") -> "<c r=\"$ref\"><f>${esc(v.substring(1))}</f></c>"
                        num.matches(v) -> "<c r=\"$ref\"><v>$v</v></c>"
                        else -> "<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>"
                    }
                )
            }
            rows.append("</row>")
        }
        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        zip(f, linkedMapOf(
            "[Content_Types].xml" to "$XML<Types xmlns=\"$CT\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>",
            "_rels/.rels" to "$XML<Relationships xmlns=\"$RL\"><Relationship Id=\"rId1\" Type=\"$OD/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to "$XML<workbook xmlns=\"$ns\" xmlns:r=\"$OD\"><sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to "$XML<Relationships xmlns=\"$RL\"><Relationship Id=\"rId1\" Type=\"$OD/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to "$XML<worksheet xmlns=\"$ns\"><sheetData>$rows</sheetData></worksheet>"
        ))
    }

    /** docx / xlsx / pptx 에서 텍스트 추출. 해당 형식이 아니면 null */
    fun extract(f: File): String? {
        val ext = f.extension.lowercase()
        if (ext != "docx" && ext != "xlsx" && ext != "pptx") return null
        val sb = StringBuilder()
        try {
            ZipFile(f).use { z ->
                z.entries().asSequence().filter { e ->
                    when (ext) {
                        "docx" -> e.name == "word/document.xml"
                        "xlsx" -> e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")
                        else -> e.name.startsWith("ppt/slides/slide") && e.name.endsWith(".xml")
                    }
                }.forEach { e ->
                    val x = z.getInputStream(e).bufferedReader().readText()
                    sb.append("== ${e.name}\n")
                        .append(x.replace(Regex("</(w:p|a:p|row|si)>"), "\n").replace(Regex("<[^>]+>"), " ").replace(Regex("[ \t]+"), " "))
                        .append("\n")
                }
            }
        } catch (e: Exception) { return null }
        return sb.toString()
    }
}
