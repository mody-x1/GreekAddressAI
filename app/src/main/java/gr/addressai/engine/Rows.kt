package gr.addressai.engine

/** One OCR word and where it was found on the photo. */
data class Word(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int, val confidence: Float = 0f)

/**
 * Rebuilds printed rows from word positions, so a house number printed far to the
 * right stays on the same row as its street.
 */
object Rows {
    fun build(words: List<Word>): String = text(group(words))

    /**
     * Two readings of the same picture, in the same coordinates. For every printed row
     * keeps the reading the engine was surer about. Words are never edited.
     */
    fun best(first: List<Word>, second: List<Word>): List<List<Word>> {
        val rows = group(first).toMutableList()
        for (other in group(second)) {
            val same = rows.indices.filter { overlaps(rows[it], other) }
            if (same.isEmpty()) rows.add(other)
            else if (worth(other) > same.maxOf { worth(rows[it]) }) {
                same.asReversed().forEach { rows.removeAt(it) }
                rows.add(other)
            }
        }
        return rows.sortedBy { r -> r.map { it.top }.average() }
    }

    fun rows(words: List<Word>): List<List<Word>> = group(words)

    fun text(rows: List<List<Word>>): String = rows.joinToString("\n") { r -> r.joinToString(" ") { it.text } }

    /** Average confidence per character, so stray marks weigh little. */
    fun sure(row: List<Word>): Double =
        row.sumOf { it.confidence.toDouble() * it.text.length } / row.sumOf { it.text.length }.coerceAtLeast(1)

    private val fieldLabel = Regex("ΔΙΕΥ|ΠΕΡ[ΙΤ]ΟΧ")
    private val streetAndNumber = Regex(":.*[Α-Ω]{4,} \\d{1,3}$")

    /** A row showing the label we need beats a surer row without it. */
    private fun worth(row: List<Word>): Double {
        val line = GreekText.normalize(row.joinToString(" ") { it.text })
        val bonus = when {
            fieldLabel.containsMatchIn(line) -> 200
            streetAndNumber.containsMatchIn(line) -> 100
            else -> 0
        }
        return sure(row) + bonus
    }

    private fun overlaps(a: List<Word>, b: List<Word>): Boolean {
        // compare only where the two rows are side by side, so tilted paper does not matter
        return b.any { y -> a.any { x ->
            val shared = minOf(x.bottom, y.bottom) - maxOf(x.top, y.top)
            shared > 0.5 * minOf(x.bottom - x.top, y.bottom - y.top) && minOf(x.right, y.right) > maxOf(x.left, y.left)
        } }
    }

    private fun group(words: List<Word>): List<List<Word>> {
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
    }
}
