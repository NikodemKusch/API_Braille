package pl.braille.reader

/** Tłumaczenie masek kropek (bit 0 = kropka 1 ... bit 5 = kropka 6) na polski tekst. */
object BrailleMapper {
    private fun m(dots: String) = dots.fold(0) { acc, c -> acc or (1 shl (c - '1')) }

    private val letters = mapOf(
        m("1") to 'a', m("12") to 'b', m("14") to 'c', m("145") to 'd', m("15") to 'e',
        m("124") to 'f', m("1245") to 'g', m("125") to 'h', m("24") to 'i', m("245") to 'j',
        m("13") to 'k', m("123") to 'l', m("134") to 'm', m("1345") to 'n', m("135") to 'o',
        m("1234") to 'p', m("12345") to 'q', m("1235") to 'r', m("234") to 's', m("2345") to 't',
        m("136") to 'u', m("1236") to 'v', m("2456") to 'w', m("1346") to 'x', m("13456") to 'y',
        m("1356") to 'z',
        // polskie znaki
        m("16") to 'ą', m("146") to 'ć', m("156") to 'ę', m("126") to 'ł', m("1456") to 'ń',
        m("346") to 'ó', m("246") to 'ś', m("2346") to 'ź', m("12456") to 'ż'
    )
    private val punctuation = mapOf(
        m("2") to ",", m("256") to ".", m("236") to "?", m("235") to "!",
        m("23") to ";", m("25") to ":", m("36") to "-"
    )
    private val digits = "1234567890"   // a..j po znaku liczby
    private val NUMBER = m("3456")
    private val CAPITAL = m("6")

    fun decode(masks: List<Int>): String {
        val sb = StringBuilder()
        var number = false
        var capital = false
        for (mask in masks) {
            when {
                mask == 0 -> { sb.append(' '); number = false }
                mask == NUMBER -> number = true
                mask == CAPITAL -> capital = true
                else -> {
                    val l = letters[mask]
                    if (number && l != null && l in 'a'..'j') {
                        sb.append(digits[l - 'a'])
                    } else if (l != null) {
                        sb.append(if (capital) l.uppercaseChar() else l)
                        number = false
                    } else {
                        val p = punctuation[mask]
                        if (p != null) {
                            sb.append(p)
                        }
                        // Ignorujemy niezidentyfikowane maseczki kropek (brak znaku '')
                    }
                    capital = false
                }
            }
        }
        val result = sb.toString().replace(Regex(" +"), " ").trim()

        // Pomiń linie, które nie zawierają liter ani cyfr (np. powstawanie przypadkowych kropek ze szumu obrazu)
        val hasAlphanumeric = result.any { it.isLetterOrDigit() }
        return if (hasAlphanumeric) result else ""
    }
}
