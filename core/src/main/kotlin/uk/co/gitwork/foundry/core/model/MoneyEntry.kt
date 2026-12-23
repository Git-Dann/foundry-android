package uk.co.gitwork.foundry.core.model

import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToLong

/** Typing an amount of money: read with this phone's decimal separator, shown in any currency. */
object MoneyEntry {
    /** Null unless it's a positive amount no larger than [most]. */
    fun amount(text: String, most: Double, locale: Locale = Locale.getDefault()): Double? {
        val separator = DecimalFormatSymbols.getInstance(locale).decimalSeparator
        val digits = text.filter { it.isNumber() || it == separator }.replace(separator, '.')
        val value = digits.toDoubleOrNull() ?: return null
        if (value <= 0 || value > most) return null
        return (value * 100).roundToLong() / 100.0
    }

    // "½" counts, so that it's refused rather than dropped from what was typed.
    private fun Char.isNumber() = category in setOf(CharCategory.DECIMAL_DIGIT_NUMBER, CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER)

    fun text(amount: Double): String = NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
        isGroupingUsed = false
    }.format(amount)

    /** The usual ones, this phone's, and the one already chosen. */
    fun currencies(chosen: String?): List<String> {
        val own = runCatching { Currency.getInstance(Locale.getDefault())?.currencyCode }.getOrNull()
        return (listOf("GBP", "EUR", "USD", "PKR") + listOfNotNull(own, chosen)).distinct()
    }

    fun name(code: String): String = currency(code)?.displayName ?: code
    fun symbol(code: String): String = currency(code)?.symbol ?: code

    private fun currency(code: String): Currency? = runCatching { Currency.getInstance(code) }.getOrNull()
}
