package com.irvingguerra.litedash.feature.music

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * El ecualizador de las pantallas NWD: su servicio de ajustes (`com.nwd.setting.service`, interfaz `SettingFeature`)
 * guarda graves, medios, agudos, el ajuste de fábrica, balance, fader y loudness en su amplificador. Código 6 pone
 * (tipo, valor) y 7 lee (tipo → valor, −1 si falla); códigos documentados por CleanLauncher (@jhontandazo008). Solo en
 * la familia NWD con el servicio instalado ([MusicRepository.equalizer]); sin probar en una NWD real.
 */
class NwdEqualizer internal constructor(context: Context, trace: (String) -> Unit) {
    private val binder = NwdBinder(context, ACTION, PACKAGE, DESCRIPTOR, "ecualizador nwd", trace)

    /** Lo que se ajusta: su tipo para el servicio y sus valores. */
    enum class Setting(val type: Int, val range: IntRange) {
        BASS(2, TONE), MID(1, TONE), TREBLE(0, TONE),
        PRESET(5, 0..8),
        BALANCE(13, TONE), FADER(12, TONE),
        LOUDNESS(17, 0..1),
    }

    /** Lo que tiene el amplificador ahora; los que no contestan no van. Vacío = el servicio no contestó. */
    suspend fun read(): Map<Setting, Int> {
        val values = LinkedHashMap<Setting, Int>()
        for (s in Setting.entries) {
            val v = suspendCancellableCoroutine { cont ->
                binder.call(CODE_GET, "leer ${s.name.lowercase()}", { it.writeInt(s.type) }, { it.readInt() }) { cont.resume(it) }
            }
            if (binder.refused) break
            if (v != null && v in s.range) values[s] = v
        }
        return values
    }

    /** Pone [value] (se acota a su rango). */
    fun set(setting: Setting, value: Int) {
        val v = value.coerceIn(setting.range)
        // Mientras espera la conexión, solo el último valor de cada ajuste (no el de otro ajuste).
        binder.send(CODE_SET, "${setting.name.lowercase()}=$v", key = setting) {
            it.writeInt(setting.type)
            it.writeInt(v)
        }
    }

    companion object {
        const val PACKAGE = "com.nwd.setting.service"
        private const val ACTION = "com.nwd.setting.service.ACTION_SETTING_SERVICE"
        private const val DESCRIPTOR = "com.nwd.setting.service.SettingFeature"
        private const val CODE_SET = 6
        private const val CODE_GET = 7
        /** Graves, medios, agudos, balance y fader: 0–14 con el centro en [CENTER]. */
        private val TONE = 0..14
        const val CENTER = 7
        /** El ajuste de fábrica «Personalizado» (lo que la persona mueve a mano). */
        const val PRESET_CUSTOM = 0
    }
}
