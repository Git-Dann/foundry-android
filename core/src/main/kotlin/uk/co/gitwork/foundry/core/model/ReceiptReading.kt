package uk.co.gitwork.foundry.core.model

import java.time.LocalDate
import java.time.YearMonth

/**
 * What a receipt seems to say. Every field is a guess, used only to fill a field the person hasn't
 * filled; they see it and can change it before sending.
 */
data class ReceiptReading(val amount: Double? = null, val date: LocalDate? = null, val vendor: String? = null) {
    companion object {
        fun from(lines: List<String>, today: LocalDate = LocalDate.now()) = ReceiptReading(amount(lines), date(lines, today), vendor(lines))

        private val totals = listOf("total", "amount due", "balance due", "to pay", "amount paid")
        private val parts = listOf("subtotal", "sub total", "sub-total", "vat", "tax", "tip", "saving")

        /**
         * The total: the amount on (or just under) a line that says total, amount due or balance, and
         * isn't a subtotal or the tax; failing that, the largest amount on the receipt.
         */
        fun amount(lines: List<String>): Double? {
            for (index in lines.indices.reversed()) {
                val line = lines[index].lowercase()
                if (totals.none { it in line } || parts.any { it in line }) continue
                (amounts(lines[index]).maxOrNull() ?: lines.getOrNull(index + 1)?.let { amounts(it).maxOrNull() })?.let { return it }
            }
            return lines.flatMap(::amounts).filter { it < 100_000 }.maxOrNull()
        }

        private val money = Regex("""(\d{1,3}(?:[,.]\d{3})+|\d+)[.,]\d{2}(?!\d)""")

        /** "42.80", "1,234.56" or "1.234,56": the last separator before two final digits is the decimal point. */
        fun amounts(line: String): List<Double> = money.findAll(line).mapNotNull { found ->
            val text = found.value
            "${text.dropLast(3).filter(Char::isDigit)}.${text.takeLast(2)}".toDoubleOrNull()
        }.toList()

        private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        private const val MONTH = """(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\.?"""
        private val yearFirst = Regex("""(?<!\d)(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})(?!\d)""")
        private val dayFirst = Regex("""(?<!\d)(\d{1,2})[-/.](\d{1,2})[-/.](20\d{2}|\d{2})(?!\d)""")
        private val dayMonth = Regex("""(?<!\d)(\d{1,2})(?:st|nd|rd|th)?[ -]?$MONTH[ ,'-]*(20\d{2}|\d{2})(?!\d)""")
        private val monthDay = Regex("""$MONTH ?(\d{1,2})(?:st|nd|rd|th)?,? +(20\d{2})(?!\d)""")

        /** The first date on it that's in the last year and not in the future. Days come first, as they do here. */
        fun date(lines: List<String>, today: LocalDate): LocalDate? {
            val text = lines.joinToString("\n").lowercase()
            fun day(year: String, month: Int, day: String): LocalDate? {
                val full = if (year.length == 2) 2000 + year.toInt() else year.toInt()
                val date = day.toInt()
                if (month !in 1..12 || date !in 1..YearMonth.of(full, month).lengthOfMonth()) return null
                return LocalDate.of(full, month, date).takeIf { it <= today.plusDays(1) && it >= today.minusYears(1) }
            }
            val found = yearFirst.findAll(text).map { it.range.first to day(it.groupValues[1], it.groupValues[2].toInt(), it.groupValues[3]) } +
                dayFirst.findAll(text).map {
                    val (first, second, year) = it.destructured
                    it.range.first to (day(year, second.toInt(), first) ?: day(year, first.toInt(), second))
                } +
                dayMonth.findAll(text).map { it.range.first to day(it.groupValues[3], months.indexOf(it.groupValues[2]) + 1, it.groupValues[1]) } +
                monthDay.findAll(text).map { it.range.first to day(it.groupValues[3], months.indexOf(it.groupValues[1]) + 1, it.groupValues[2]) }
            return found.filter { it.second != null }.minByOrNull { it.first }?.second
        }

        // Whole words, so a taxi firm or a tableware shop isn't taken for a heading.
        private val notNames = Regex("""\b(receipt|invoice|tax|vat|tel|phone|order|table|welcome)\b|www|http|\.com|\.co\.uk""")

        /** The business's name: the first line near the top that is mostly letters and isn't a heading or an address on the web. */
        fun vendor(lines: List<String>): String? {
            val line = lines.take(6).map(String::trim).firstOrNull { line ->
                val letters = line.count(Char::isLetter)
                line.length in 3..40 && letters >= 3 && letters.toDouble() / line.length > 0.6 && !notNames.containsMatchIn(line.lowercase())
            } ?: return null
            return if (line == line.uppercase()) line.lowercase().split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else line
        }
    }
}
