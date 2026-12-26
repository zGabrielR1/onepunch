package app.onepunch.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.roundToLong

const val DAY = 86_400_000L

fun newId(): String = UUID.randomUUID().toString()

/** 1:12, or 1:02:03 from one hour on. */
fun clock(seconds: Long): String {
    val total = seconds.coerceAtLeast(0)
    val (h, m, s) = Triple(total / 3600, total / 60 % 60, (total % 60).pad())
    return if (h > 0) "$h:${m.pad()}:$s" else "$m:$s"
}

private fun Long.pad() = toString().padStart(2, '0')

/** A number never leaves its unit at the end of a line. */
fun keep(text: String): String = text.replace(' ', '\u00a0')

/** 48 min, 1 h 05 min */
fun duration(ms: Long): String {
    val minutes = (ms / 60_000.0).roundToLong().coerceAtLeast(0)
    return keep(if (minutes < 60) "$minutes min" else "${minutes / 60} h ${(minutes % 60).pad()} min")
}

/** Rest between sets: 45 s, 2 min, 2 min 30 s */
fun restLabel(seconds: Int): String {
    if (seconds == 0) return "sem descanso"
    val (m, s) = seconds / 60 to seconds % 60
    return keep(listOfNotNull("$m min".takeIf { m > 0 }, "$s s".takeIf { s > 0 }).joinToString(" "))
}

// Calendar arithmetic goes through dates so a daylight-saving day is still one day.
private fun zoned(time: Long): ZonedDateTime = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
private fun LocalDate.start() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
fun dateOf(time: Long): LocalDate = zoned(time).toLocalDate()

fun startOfDay(time: Long): Long = dateOf(time).start()
fun startOfDay(date: LocalDate): Long = date.start()
fun addDays(time: Long, days: Long): Long = zoned(time).plusDays(days).toInstant().toEpochMilli()
fun daysBetween(from: Long, to: Long): Long = ChronoUnit.DAYS.between(dateOf(from), dateOf(to))

/** Weeks start on Monday. */
fun startOfWeek(time: Long): Long = dateOf(time).let { it.minusDays(it.dayOfWeek.value - 1L) }.start()

// Written out instead of taken from the device, so both clients read the same.
private val MONTHS = listOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho",
    "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)
private val WEEKDAYS = listOf(
    "segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira", "sábado", "domingo",
)

fun weekdayName(date: LocalDate) = WEEKDAYS[date.dayOfWeek.value - 1]

/** 12 dez, or 12 dez 2025 when it was another year */
fun dayLabel(time: Long, now: Long = System.currentTimeMillis()): String {
    val date = dateOf(time)
    val day = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1].take(3)}"
    return if (date.year == dateOf(now).year) day else "$day ${date.year}"
}

/** Sexta-feira, 12 de dezembro */
fun longDay(time: Long): String = dateOf(time).let { "${weekdayName(it).capital()}, ${it.dayOfMonth} de ${MONTHS[it.monthValue - 1]}" }

/** Dezembro de 2026 */
fun monthLabel(time: Long): String = dateOf(time).let { "${MONTHS[it.monthValue - 1].capital()} de ${it.year}" }

/** 18:05 */
fun hourLabel(time: Long): String = zoned(time).let { "${it.hour.toLong().pad()}:${it.minute.toLong().pad()}" }

fun String.capital(): String = replaceFirstChar { it.uppercase(PT_BR) }

/** hoje, ontem, há 5 dias, 12 dez */
fun ago(time: Long, now: Long = System.currentTimeMillis()): String = when (val days = daysBetween(time, now)) {
    in Long.MIN_VALUE..0 -> "hoje"
    1L -> "ontem"
    in 2..13 -> "há $days dias"
    else -> dayLabel(time, now)
}
