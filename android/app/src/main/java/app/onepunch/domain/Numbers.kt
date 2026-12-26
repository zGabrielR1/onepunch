package app.onepunch.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.floor
import kotlin.math.pow

// Typed text becomes a number only when it clearly is one. Both the Brazilian
// comma and the point work as the decimal mark.
private val WEIGHT = Regex("[0-9]+\\.?[0-9]*|\\.[0-9]+")
private val REPS = Regex("[0-9]{1,9}")

const val MAX_WEIGHT = 2000.0
const val MAX_REPS = 1000

fun parseWeight(text: String): Double? =
    text.trim().replaceFirst(',', '.').takeIf(WEIGHT::matches)?.toDouble()

fun parseReps(text: String): Int? = text.trim().takeIf(REPS::matches)?.toInt()

enum class Field { WEIGHT, REPS }

data class SetProblem(val field: Field, val text: String)

/** What stops a set from being completed, or null. */
fun setProblem(weight: String, reps: String): SetProblem? {
    val kg = parseWeight(weight)
    val count = parseReps(reps)
    return when {
        kg == null && weight.isBlank() -> SetProblem(Field.WEIGHT, "Falta a carga. Sem peso, use 0.")
        kg == null -> SetProblem(Field.WEIGHT, "A carga precisa ser um número, como 22,5.")
        kg > MAX_WEIGHT -> SetProblem(Field.WEIGHT, "A carga pode ir até 2.000 kg.")
        count == null || count == 0 -> SetProblem(Field.REPS, "Faltam as repetições.")
        count > MAX_REPS -> SetProblem(Field.REPS, "As repetições podem ir até 1.000.")
        else -> null
    }
}

fun roundTo(value: Double, places: Int): Double {
    val scale = 10.0.pow(places)
    return floor(value * scale + 0.5) / scale
}

/** For reading: 1.250,5 */
fun formatNumber(value: Double): String {
    val text = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    val whole = text.removePrefix("-").substringBefore('.')
    val grouped = whole.reversed().chunked(3).joinToString(".").reversed()
    val decimals = text.substringAfter('.', "")
    return (if (text.startsWith("-")) "-" else "") + grouped + if (decimals.isEmpty()) "" else ",$decimals"
}

fun formatNumber(value: Int): String = formatNumber(value.toDouble())

/** For a field the user can keep editing: 1250,5 */
fun inputText(value: Double): String =
    BigDecimal.valueOf(roundTo(value, 3)).stripTrailingZeros().toPlainString().replace('.', ',')

fun plural(count: Int, one: String, many: String): String = "${formatNumber(count)} ${if (count == 1) one else many}"

/** One step up or down from what is typed. An empty field starts at zero. */
fun stepWeight(text: String, delta: Double): String =
    inputText(roundTo((parseWeight(text) ?: 0.0) + delta, 3).coerceIn(0.0, MAX_WEIGHT))

fun stepReps(text: String, delta: Int): String = ((parseReps(text) ?: 0) + delta).coerceIn(1, MAX_REPS).toString()
