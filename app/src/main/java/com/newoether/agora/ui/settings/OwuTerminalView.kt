package com.newoether.agora.ui.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/** Native VT screen with cursor, alternate buffer, scroll regions and keyboard input. */
internal class OwuTerminalView(context: Context) : View(context) {
    var send: ((String) -> Unit)? = null
    var resize: ((Int, Int) -> Unit)? = null
    var cols = 80; private set
    var rows = 24; private set
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textSize = 12 * resources.displayMetrics.scaledDensity }
    private val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE).onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var remaining = byteArrayOf()
    private data class Cell(val text: Char = ' ', val fg: Int = 0xffeeeeee.toInt(), val bg: Int = 0xff171717.toInt())
    private var screen = Array(rows) { Array(cols) { Cell() } }
    private var primary: Array<Array<Cell>>? = null
    private var x = 0; private var y = 0; private var savedX = 0; private var savedY = 0
    private var top = 0; private var bottom = rows - 1
    private var fg = 0xffeeeeee.toInt(); private var bg = 0xff171717.toInt()
    private var escape = ""; private var osc = false; private var cursor = true; private var appCursor = false
    private val colors = intArrayOf(0xff171717.toInt(), 0xffef5350.toInt(), 0xff66bb6a.toInt(), 0xffffca28.toInt(), 0xff42a5f5.toInt(), 0xffab47bc.toInt(), 0xff26c6da.toInt(), 0xffeeeeee.toInt())
    init { isFocusable = true; isFocusableInTouchMode = true; setBackgroundColor(bg) }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val nextCols = (w / paint.measureText("M")).toInt().coerceIn(20, 240)
        val nextRows = (h / (paint.fontSpacing)).toInt().coerceIn(5, 100)
        val next = Array(nextRows) { row -> Array(nextCols) { col -> screen.getOrNull(row)?.getOrNull(col) ?: Cell() } }
        cols = nextCols; rows = nextRows; screen = next; x = x.coerceAtMost(cols - 1); y = y.coerceAtMost(rows - 1); top = 0; bottom = rows - 1
        resize?.invoke(cols, rows)
    }
    fun feed(bytes: ByteArray) {
        val buffer = ByteBuffer.wrap(remaining + bytes); val chars = CharBuffer.allocate(buffer.remaining() + 1)
        decoder.decode(buffer, chars, false); remaining = ByteArray(buffer.remaining()).also { buffer.get(it) }; chars.flip()
        while (chars.hasRemaining()) accept(chars.get())
        invalidate()
    }
    private fun line() { if (y == bottom) { for (row in top until bottom) screen[row] = screen[row + 1]; screen[bottom] = Array(cols) { Cell(bg = bg) } } else y = (y + 1).coerceAtMost(rows - 1) }
    private fun accept(ch: Char) {
        if (osc) { if (ch == '\u0007' || escape.endsWith("\u001b") && ch == '\\') { osc = false; escape = "" } else escape = if (ch == '\u001b') "\u001b" else ""; return }
        if (escape.isNotEmpty()) {
            escape += ch
            when {
                escape == "\u001b]" -> { osc = true; escape = "" }
                escape == "\u001b[" -> Unit
                escape.startsWith("\u001b[") && ch in '@'..'~' -> { csi(escape.substring(2)); escape = "" }
                escape.length == 2 && ch != '[' -> { when (ch) { '7' -> { savedX = x; savedY = y }; '8' -> { x = savedX.coerceIn(0, cols - 1); y = savedY.coerceIn(0, rows - 1) }; 'D' -> line(); 'E' -> { x = 0; line() }; 'M' -> if (y > top) y-- }; escape = "" }
                escape.length > 128 -> escape = ""
            }; return
        }
        when (ch) {
            '\u001b' -> escape = "\u001b"
            '\r' -> x = 0
            '\n', '\u000b', '\u000c' -> line()
            '\b' -> x = (x - 1).coerceAtLeast(0)
            '\t' -> x = ((x / 8 + 1) * 8).coerceAtMost(cols - 1)
            else -> if (ch >= ' ') { if (x >= cols) { x = 0; line() }; screen[y][x++] = Cell(ch, fg, bg) }
        }
    }
    private fun csi(raw: String) {
        val op = raw.last(); val privateMode = raw.startsWith('?')
        val args = raw.dropLast(1).removePrefix("?").split(';').map { it.toIntOrNull() ?: 0 }
        fun a(index: Int = 0, default: Int = 1) = (args.getOrNull(index) ?: 0).let { if (it == 0) default else it }
        when (op) {
            'A' -> y = (y - a()).coerceAtLeast(top); 'B' -> y = (y + a()).coerceAtMost(bottom)
            'C' -> x = (x + a()).coerceAtMost(cols - 1); 'D' -> x = (x - a()).coerceAtLeast(0)
            'H', 'f' -> { y = (a() - 1).coerceIn(0, rows - 1); x = (a(1) - 1).coerceIn(0, cols - 1) }
            'G' -> x = (a() - 1).coerceIn(0, cols - 1); 'd' -> y = (a() - 1).coerceIn(0, rows - 1)
            'J' -> when (a(default = 0)) { 2, 3 -> screen = Array(rows) { Array(cols) { Cell(bg = bg) } }; 0 -> { for (row in y until rows) for (col in if (row == y) x.coerceAtMost(cols - 1) until cols else 0 until cols) screen[row][col] = Cell(bg = bg) }; 1 -> { for (row in 0..y) for (col in 0..if (row == y) x.coerceAtMost(cols - 1) else cols - 1) screen[row][col] = Cell(bg = bg) } }
            'K' -> { val range = when (a(default = 0)) { 1 -> 0..x.coerceAtMost(cols - 1); 2 -> 0 until cols; else -> x.coerceAtMost(cols - 1) until cols }; for (col in range) screen[y][col] = Cell(bg = bg) }
            'P' -> { val start = x.coerceAtMost(cols - 1); repeat(a().coerceAtMost(cols)) { for (col in start until cols - 1) screen[y][col] = screen[y][col + 1]; screen[y][cols - 1] = Cell(bg = bg) } }
            '@' -> { val start = x.coerceAtMost(cols - 1); repeat(a().coerceAtMost(cols)) { for (col in cols - 1 downTo start + 1) screen[y][col] = screen[y][col - 1]; screen[y][start] = Cell(bg = bg) } }
            'r' -> { top = (a() - 1).coerceIn(0, rows - 1); bottom = (a(1, rows) - 1).coerceIn(top, rows - 1); x = 0; y = 0 }
            's' -> { savedX = x; savedY = y }; 'u' -> { x = savedX.coerceIn(0, cols - 1); y = savedY.coerceIn(0, rows - 1) }
            'm' -> { var i = 0; while (i < args.size) { val value = args[i]; when (value) { 0 -> { fg = colors[7]; bg = colors[0] }; 7 -> { val old = fg; fg = bg; bg = old }; in 30..37 -> fg = colors[value - 30]; in 40..47 -> bg = colors[value - 40]; 39 -> fg = colors[7]; 49 -> bg = colors[0]; in 90..97 -> fg = colors[value - 90]; in 100..107 -> bg = colors[value - 100]; 38, 48 -> if (args.getOrNull(i + 1) == 2 && i + 4 < args.size) { val color = android.graphics.Color.rgb(args[i + 2].coerceIn(0,255), args[i + 3].coerceIn(0,255), args[i + 4].coerceIn(0,255)); if (value == 38) fg = color else bg = color; i += 4 } }; i++ } }
            'h', 'l' -> if (privateMode) args.forEach { mode -> when (mode) { 1 -> appCursor = op == 'h'; 25 -> cursor = op == 'h'; 1049 -> if (op == 'h' && primary == null) { primary = screen; screen = Array(rows) { Array(cols) { Cell() } }; savedX = x; savedY = y; x = 0; y = 0 } else if (op == 'l' && primary != null) { val old = primary!!; screen = Array(rows) { row -> Array(cols) { col -> old.getOrNull(row)?.getOrNull(col) ?: Cell() } }; primary = null; x = savedX.coerceIn(0, cols - 1); y = savedY.coerceIn(0, rows - 1) } } }
            'n' -> if (a(default = 0) == 6) send?.invoke("\u001b[${y + 1};${x.coerceAtMost(cols - 1) + 1}R")
        }
    }
    override fun onDraw(canvas: Canvas) {
        val width = paint.measureText("M"); val height = paint.fontSpacing
        for (row in 0 until rows) for (col in 0 until cols) { val cell = screen[row][col]; paint.color = cell.bg; canvas.drawRect(col * width, row * height, (col + 1) * width, (row + 1) * height, paint); paint.color = cell.fg; canvas.drawText(cell.text.toString(), col * width, row * height - paint.fontMetrics.ascent, paint) }
        if (cursor && hasFocus()) { paint.color = 0x88ffffff.toInt(); canvas.drawRect(x.coerceAtMost(cols - 1) * width, y * height, (x.coerceAtMost(cols - 1) + 1) * width, (y + 1) * height, paint) }
    }
    fun showKeyboard() { requestFocus(); (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT) }
    override fun onTouchEvent(event: MotionEvent): Boolean { if (event.action == MotionEvent.ACTION_UP) { performClick(); showKeyboard() }; return true }
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NONE
        return object : BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean { send?.invoke(text?.toString().orEmpty()); return true }
            override fun setComposingText(text: CharSequence?, newCursorPosition: Int) = commitText(text, newCursorPosition)
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean { repeat(beforeLength.coerceAtMost(100)) { send?.invoke("\u007f") }; return true }
            override fun sendKeyEvent(event: KeyEvent): Boolean { return this@OwuTerminalView.dispatchKeyEvent(event) }
        }
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val input = when (keyCode) { KeyEvent.KEYCODE_ENTER -> "\r"; KeyEvent.KEYCODE_DEL -> "\u007f"; KeyEvent.KEYCODE_TAB -> "\t"; KeyEvent.KEYCODE_ESCAPE -> "\u001b"; KeyEvent.KEYCODE_DPAD_UP -> if (appCursor) "\u001bOA" else "\u001b[A"; KeyEvent.KEYCODE_DPAD_DOWN -> if (appCursor) "\u001bOB" else "\u001b[B"; KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D"; KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C"; else -> event.unicodeChar.takeIf { it > 0 }?.let { if (event.isCtrlPressed) ((it and 31).toChar()).toString() else it.toChar().toString() } }
        if (input != null) { send?.invoke(input); return true }; return super.onKeyDown(keyCode, event)
    }
}
