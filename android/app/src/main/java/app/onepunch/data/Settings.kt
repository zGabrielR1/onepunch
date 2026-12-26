package app.onepunch.data

import app.onepunch.domain.Bars
import app.onepunch.domain.Gear
import app.onepunch.domain.PLATES
import app.onepunch.domain.Plate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class Settings(
    val gear: Gear = Gear(),
    val sound: Boolean = true,
    val vibrate: Boolean = true,
    val keepAwake: Boolean = true,
    /** Where the user's own server is, or empty. */
    val server: String = "",
    val autoSync: Boolean = false,
    /** The app explains the rest alert once, and never insists. */
    val alertOffered: Boolean = false,
)

fun Settings.json(): JSONObject = JSONObject()
    .put("bars", JSONObject().put("barbell", gear.bars.barbell).put("ez", gear.bars.ez).put("smith", gear.bars.smith))
    .put("plates", JSONArray(gear.plates))
    .put("sound", sound).put("vibrate", vibrate).put("keepAwake", keepAwake)
    .put("server", server).put("autoSync", autoSync).put("alertOffered", alertOffered)

/** Preferences are not records: anything odd falls back to its default. */
fun readSettings(text: String?): Settings {
    val default = Settings()
    val json = try {
        JSONObject(text ?: return default)
    } catch (_: JSONException) {
        return default
    }
    val bars = json.optJSONObject("bars")
    fun bar(name: String, kg: Double) = (bars?.opt(name) as? Number)?.toDouble()?.takeIf { it in 0.0..100.0 } ?: kg
    fun flag(name: String, value: Boolean) = json.opt(name) as? Boolean ?: value
    val plates = json.optJSONArray("plates")?.let { array -> List(array.length()) { (array.opt(it) as? Number)?.toDouble() } }
    return Settings(
        gear = Gear(
            bars = default.gear.bars.let { Bars(bar("barbell", it.barbell), bar("ez", it.ez), bar("smith", it.smith)) },
            plates = plates?.let { own -> PLATES.map(Plate::kg).filter { it in own } } ?: default.gear.plates,
        ),
        sound = flag("sound", default.sound),
        vibrate = flag("vibrate", default.vibrate),
        keepAwake = flag("keepAwake", default.keepAwake),
        server = json.opt("server") as? String ?: default.server,
        autoSync = flag("autoSync", default.autoSync),
        alertOffered = flag("alertOffered", default.alertOffered),
    )
}
