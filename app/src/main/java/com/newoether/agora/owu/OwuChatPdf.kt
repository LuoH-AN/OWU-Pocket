package com.newoether.agora.owu

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

/** Native, selectable Unicode text with pagination. Raw graph/attachment bytes belong to JSON. */
fun writeOwuChatPdf(text: String, output: OutputStream) {
    val document = PdfDocument()
    var openPage: PdfDocument.Page? = null
    try {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = Color.DKGRAY }
        var number = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()).also { openPage = it }
        var y = 40
        fun nextPage() {
            page.canvas.drawText(number.toString(), 550f, 820f, footer)
            document.finishPage(page)
            openPage = null
            number++
            page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()).also { openPage = it }
            y = 40
        }
        // Paragraph chunks keep even large structured tool output bounded during layout.
        text.lineSequence().forEach { paragraph ->
            paragraph.ifEmpty { " " }.chunked(4096).forEach { chunk ->
                val layout = StaticLayout.Builder.obtain(chunk, 0, chunk.length, paint, 515)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
                var line = 0
                while (line < layout.lineCount) {
                    if (y + layout.getLineBottom(line) - layout.getLineTop(line) > 792) nextPage()
                    val first = line
                    val top = layout.getLineTop(first)
                    while (line < layout.lineCount && y + layout.getLineBottom(line) - top <= 792) line++
                    val height = layout.getLineBottom(line - 1) - top
                    page.canvas.save()
                    page.canvas.clipRect(40, y, 555, y + height)
                    page.canvas.translate(40f, (y - top).toFloat())
                    layout.draw(page.canvas)
                    page.canvas.restore()
                    y += height
                }
                y += 5
            }
        }
        page.canvas.drawText(number.toString(), 550f, 820f, footer)
        document.finishPage(page)
        openPage = null
        document.writeTo(output)
    } finally {
        openPage?.let { document.finishPage(it) }
        document.close()
    }
}
