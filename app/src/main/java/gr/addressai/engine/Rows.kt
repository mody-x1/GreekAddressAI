package gr.addressai.engine

/** One OCR word and where it was found on the photo. */
data class Word(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Rebuilds printed rows from word positions, so a house number printed far to the
 * right stays on the same row as its street.
 */
object Rows {
    fun build(words: List<Word>): String {
        val rows = mutableListOf<MutableList<Word>>()
        // left to right, each word joins the row whose last word is level with it (follows tilted paper)
        for (w in words.filter { it.text.isNotBlank() }.sortedBy { it.left }) {
            val middle = (w.top + w.bottom) / 2
            val row = rows.filter {
                val last = it.last()
                val height = minOf(last.bottom - last.top, w.bottom - w.top)
                Math.abs((last.top + last.bottom) / 2 - middle) <= height * 0.7 && w.left >= last.right - height
            }.minByOrNull { Math.abs((it.last().top + it.last().bottom) / 2 - middle) }
            if (row == null) rows += mutableListOf(w) else row += w
        }
        return rows.sortedBy { r -> r.map { it.top }.average() }
            .joinToString("\n") { r -> r.joinToString(" ") { it.text } }
    }
}
