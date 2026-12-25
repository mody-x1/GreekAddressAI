package gr.addressai.engine

import java.text.Normalizer

/** Text helpers. Pure Kotlin (no Android) so they can be unit tested anywhere. */
object GreekText {
    private val latinToGreek = mapOf(
        'A' to 'Α', 'B' to 'Β', 'E' to 'Ε', 'Z' to 'Ζ', 'H' to 'Η', 'I' to 'Ι', 'K' to 'Κ',
        'M' to 'Μ', 'N' to 'Ν', 'O' to 'Ο', 'P' to 'Ρ', 'T' to 'Τ', 'Y' to 'Υ', 'X' to 'Χ'
    )

    /** Upper case, no accents. */
    fun normalize(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .uppercase()

    fun isGreek(c: Char) = c in 'Α'..'Ω'

    /** Fix Latin look-alikes, only inside words that already contain Greek letters. */
    fun fixLookAlikes(token: String): String =
        if (token.any(::isGreek)) token.map { latinToGreek[it] ?: it }.joinToString("") else token

    /** Fix letters read instead of digits, only in tokens that are clearly numbers. */
    fun fixDigits(token: String): String {
        val digits = token.count { it.isDigit() }
        if (digits == 0 || Regex("\\d+(ΗΣ|ΟΥ|ΗΝ)").matches(token)) return token
        var t = token.replace(Regex("(?<=\\d)[OΟ](?![A-ZΑ-Ω])"), "0")
        t = t.replace(Regex("(?<=\\d)[OΟ](?=\\d)"), "0")
        t = t.replace(Regex("^[IΙL|](?=\\d)"), "1")
        t = t.replace(Regex("(?<=\\d)[IΙL|](?=\\d)"), "1")
        return t
    }

    fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }

    fun similarity(a: String, b: String): Double {
        val max = maxOf(a.length, b.length)
        return if (max == 0) 0.0 else 1.0 - distance(a, b).toDouble() / max
    }
}
