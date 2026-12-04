package com.irvingguerra.litedash

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.irvingguerra.litedash.core.ui.IconButton
import com.irvingguerra.litedash.core.ui.Icons
import com.irvingguerra.litedash.core.ui.Label
import com.irvingguerra.litedash.core.ui.Segmented
import com.irvingguerra.litedash.core.ui.SwitchRow
import com.irvingguerra.litedash.core.ui.Typography
import com.irvingguerra.litedash.feature.music.NwdEqualizer
import com.irvingguerra.litedash.feature.music.NwdEqualizer.Setting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * El ecualizador del amplificador de las pantallas NWD ([NwdEqualizer]): ajuste de fábrica, graves, medios, agudos,
 * loudness, balance y fader, con + y − (sin arrastrar: en el auto falla). Solo si la pantalla lo tiene y contesta.
 */
@Composable
internal fun EqualizerCard(d: Dependencies) {
    val eq by produceState<NwdEqualizer?>(null, d.music) { value = withContext(Dispatchers.IO) { d.music.equalizer } }
    val equalizer = eq ?: return
    // Lo que tiene el amplificador; [reread] lo vuelve a pedir (un ajuste de fábrica cambia los tonos).
    var reread by remember { mutableIntStateOf(0) }
    var values by remember { mutableStateOf<Map<Setting, Int>?>(null) }
    LaunchedEffect(equalizer, reread) {
        if (reread > 0) delay(EQ_REREAD_MS)
        values = equalizer.read()
    }
    val now = values ?: return
    if (now.isEmpty()) return
    fun put(setting: Setting, value: Int) {
        val v = value.coerceIn(setting.range)
        if (now[setting] == v) return
        equalizer.set(setting, v)
        values = now + (setting to v)
        if (setting == Setting.PRESET || Setting.PRESET in now) reread++
    }
    SettingsCard(stringResource(R.string.eq_title), stringResource(R.string.eq_help)) {
        now[Setting.PRESET]?.let { preset ->
            val names = listOf(
                R.string.eq_preset_custom, R.string.eq_preset_standard, R.string.eq_preset_pop, R.string.eq_preset_rock,
                R.string.eq_preset_classical, R.string.eq_preset_jazz, R.string.eq_preset_dance, R.string.eq_preset_movie,
                R.string.eq_preset_hall,
            ).map { stringResource(it) }
            Segmented(names.indices.map { it to names[it] }, preset, { put(Setting.PRESET, it) }, Modifier.fillMaxWidth(), check = true)
        }
        for ((setting, name) in listOf(Setting.BASS to R.string.eq_bass, Setting.MID to R.string.eq_mid, Setting.TREBLE to R.string.eq_treble)) {
            now[setting]?.let { EqStepper(stringResource(name), it) { v -> put(setting, v) } }
        }
        now[Setting.LOUDNESS]?.let { SwitchRow(stringResource(R.string.eq_loudness), it == 1, { on -> put(Setting.LOUDNESS, if (on) 1 else 0) }, stringResource(R.string.eq_loudness_help)) }
        now[Setting.BALANCE]?.let { EqStepper(stringResource(R.string.eq_balance), it) { v -> put(Setting.BALANCE, v) } }
        now[Setting.FADER]?.let { EqStepper(stringResource(R.string.eq_fader), it) { v -> put(Setting.FADER, v) } }
    }
}

/** Un renglón: nombre, −, el valor desde el centro (−7 a +7) y +. */
@Composable
private fun EqStepper(name: String, value: Int, onChange: (Int) -> Unit) {
    val shown = value - NwdEqualizer.CENTER
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label(name, Typography.body, maxLines = 1, modifier = Modifier.weight(1f))
        IconButton(Icons.minus, { onChange(value - 1) }, size = 44.dp, label = "$name −")
        Label(
            if (shown > 0) "+$shown" else shown.toString(), Typography.subtitle.copy(textAlign = TextAlign.Center), maxLines = 1,
            modifier = Modifier.width(56.dp),
        )
        IconButton(Icons.plus, { onChange(value + 1) }, size = 44.dp, label = "$name +")
    }
}

/** Tras cambiar el ajuste de fábrica, cuándo volver a leer los tonos (el amplificador los cambia). */
private const val EQ_REREAD_MS = 400L
