package app.onepunch.domain

import kotlin.math.floor
import kotlin.math.roundToInt

/** [height] and [width] are drawing units: a 25 kg plate is 100 high. */
data class Plate(val kg: Double, val color: Long, val height: Int, val width: Int)

// Same values as contract/design.json; ContractTest compares them.
val PLATES = listOf(
    Plate(25.0, 0xFFD5342B, 100, 17),
    Plate(20.0, 0xFF2F6FD6, 94, 15),
    Plate(15.0, 0xFFF0B400, 86, 13),
    Plate(10.0, 0xFF2E8B57, 74, 11),
    Plate(5.0, 0xFFF1EFE8, 56, 9),
    Plate(2.5, 0xFF6F757C, 44, 7),
    Plate(2.0, 0xFF8D9094, 40, 7),
    Plate(1.5, 0xFF6F757C, 36, 6),
    Plate(1.25, 0xFF8D9094, 34, 6),
    Plate(1.0, 0xFF6F757C, 31, 5),
    Plate(0.5, 0xFF8D9094, 27, 5),
)
val DEFAULT_PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

data class Bars(val barbell: Double = 20.0, val ez: Double = 10.0, val smith: Double = 15.0)

/** What the user's gym has. */
data class Gear(val bars: Bars = Bars(), val plates: List<Double> = DEFAULT_PLATES)

/** [missing] is what the plates could not make up; negative when the bar alone is too heavy. */
data class LoadedBar(val bar: Double, val sides: Int, val perSide: List<Double>, val loaded: Double, val missing: Double)

private const val UNIT = 0.25

/**
 * Plates for one side of the bar: the fewest pieces that make the load, heaviest
 * first. If it cannot be made exactly, the closest load below it.
 */
fun loadBar(total: Double, bar: Double, plates: List<Double>, sides: Int = 2): LoadedBar {
    val sizes = plates.filter { it > 0 }.distinct().sortedDescending()
    val steps = sizes.map { (it / UNIT).roundToInt() }
    val target = floor((total - bar) / sides / UNIT + 1e-9).toInt().coerceAtLeast(0)
    val fewest = IntArray(target + 1) { NONE }
    fewest[0] = 0
    for (amount in 1..target) for (step in steps)
        if (step <= amount && fewest[amount - step] + 1 < fewest[amount]) fewest[amount] = fewest[amount - step] + 1

    var left = target
    while (fewest[left] == NONE) left--
    val perSide = buildList {
        while (left > 0) {
            val pick = steps.indexOfFirst { it <= left && fewest[left - it] == fewest[left] - 1 }
            add(sizes[pick])
            left -= steps[pick]
        }
    }
    val loaded = bar + sides * perSide.sum()
    return LoadedBar(bar, sides, perSide, loaded, total - loaded)
}

private const val NONE = Int.MAX_VALUE - 1

/** The loaded bar for an exercise, or null when it does not use plates. */
fun barFor(exercise: Exercise, total: Double, gear: Gear): LoadedBar? {
    val bar = when (exercise.load) {
        Load.BARBELL, Load.LANDMINE -> gear.bars.barbell
        Load.EZ -> gear.bars.ez
        Load.SMITH -> gear.bars.smith
        else -> return null
    }
    return loadBar(total, bar, gear.plates, if (exercise.load == Load.LANDMINE) 1 else 2)
}
