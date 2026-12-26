package app.onepunch.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.addPathNodes
import app.onepunch.contract
import app.onepunch.values
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Both apps look the same because both match the files in contract/. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class LookTest {
    private fun hex(color: Color) = "#%06x".format(color.toArgb() and 0xFFFFFF)

    @Test
    fun `the colours are the ones both apps share`() {
        val own = with(Palette) {
            mapOf("ground" to ground, "raised" to raised, "current" to current, "line" to line, "steel" to steel, "muted" to muted, "chalk" to chalk, "ink" to ink)
        }
        assertEquals(values(contract("design.json").getJSONObject("colors")), own.mapValues { hex(it.value) })
    }

    @Test
    fun `text is easy to read on every ground it is used on`() {
        fun contrast(a: Color, b: Color): Float {
            val (one, two) = a.luminance() to b.luminance()
            return (max(one, two) + 0.05f) / (min(one, two) + 0.05f)
        }
        with(Palette) {
            for (ground in listOf(ground, raised, current)) for (text in listOf(chalk, muted)) assertTrue(contrast(text, ground) >= 4.5f)
            assertTrue(contrast(ink, chalk) >= 7f)
            assertTrue("hints in empty fields", contrast(steel, ground) >= 4.5f)
            assertTrue("edges of fields and switches", contrast(steel, current) >= 3f)
        }
    }

    @Test
    fun `the icons are the ones both apps share`() {
        val shared = values(contract("icons.json")) as Map<*, *>
        val own = Glyph.entries.associate { it.name.lowercase() to it.path }
        assertEquals(shared, own)
        for (glyph in Glyph.entries) assertTrue(glyph.name, addPathNodes(glyph.path).isNotEmpty())
    }

    @Test
    fun `the axis of a chart has round values around everything`() {
        assertEquals(listOf(60.0, 65.0, 70.0, 75.0, 80.0), ticks(62.5, 77.5))
        assertEquals(listOf(0.0, 50.0, 100.0, 150.0), ticks(5.0, 140.0))
        for ((low, high) in listOf(0.0 to 0.0, 80.0 to 80.0, 0.0 to 2.0, 12.0 to 1000.0, 97.5 to 100.0)) {
            val marks = ticks(low, high)
            assertTrue("$low to $high: $marks", marks.first() <= low && marks.last() >= high && marks.first() < marks.last())
            assertTrue("$low to $high: $marks", marks.size in 2..6)
        }
    }
}
