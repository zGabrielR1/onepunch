package app.onepunch.domain

// How loads and sets read on screen. The web client uses the same wording.

/** 4 × 6–8 */
fun Spec.scheme(): String = keep("$sets × $reps" + if ((repsMax ?: 0) > reps) "–$repsMax" else "")

fun kilos(weight: Double): String = keep("${formatNumber(weight)} kg")

/** 80 kg, peso do corpo, +10 kg, 40 kg de ajuda */
fun loadText(weight: Double, load: Load): String {
    val kg = kilos(weight)
    return when {
        load == Load.ASSISTED -> "$kg de ajuda"
        load == Load.BODYWEIGHT && weight == 0.0 -> "peso do corpo"
        load == Load.BODYWEIGHT -> "+$kg"
        else -> kg
    }
}

fun setText(set: DoneSet, load: Load): String = "${loadText(set.weight, load)} ×\u00a0${set.reps}"

/** Sets in the order they were done, equal loads together: 80 kg × 8, 8, 7 · 85 kg × 5 */
fun setsText(sets: List<DoneSet>, load: Load): String {
    val runs = mutableListOf<Pair<Double, MutableList<Int>>>()
    for (set in sets) {
        if (runs.lastOrNull()?.first == set.weight) runs.last().second += set.reps
        else runs += set.weight to mutableListOf(set.reps)
    }
    return runs.joinToString(" · ") { (weight, reps) -> "${loadText(weight, load)} ×\u00a0${reps.joinToString(", ")}" }
}

/** What goes on the bar: 25 · 5 por lado */
fun platesText(loaded: LoadedBar): String {
    if (loaded.missing < 0) return "Menos que a barra, que pesa ${kilos(loaded.bar)}"
    val plates =
        if (loaded.perSide.isEmpty()) "Só a barra de ${kilos(loaded.bar)}"
        else loaded.perSide.joinToString(" · ", transform = ::formatNumber) + if (loaded.sides == 2) " por lado" else " de um lado"
    return if (loaded.missing > 0) "$plates, soma ${kilos(loaded.loaded)}: faltam ${kilos(loaded.missing)}" else plates
}

/** The part of a load each hand holds, when the number is a sum. */
fun handsText(weight: Double, load: Load): String? =
    if (load == Load.DUMBBELLS && weight > 0) "2 halteres de ${kilos(weight / 2)}" else null
