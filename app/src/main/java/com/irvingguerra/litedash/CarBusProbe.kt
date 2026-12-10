package com.irvingguerra.litedash

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Diagnóstico de la caja CAN (etapa C0 de PLAN_CANBUS), solo para el reporte: no prende nada ni se queda escuchando.
 *
 * HCN / Hengchen (issue #7, reporte 3DE20A, Essgoo con caja Raise): su app CarInfo (`com.hcn.autocan`) ya lee la caja y
 * deja el estado de cada puerta en las propiedades `persist.vendor.cem.cardoor1..5` (delantera izq., delantera der.,
 * trasera izq., trasera der., cajuela) y las direccionales en `light0..2`. Falta saber si Android deja que otra app las
 * lea (SELinux) y qué valor significa abierta: el reporte copia lo que se lee, tal cual.
 */
internal object CarBusProbe {
    private const val HCN_CARINFO = "com.hcn.autocan"
    private const val HCN_PREFIX = "persist.vendor.cem."
    private val HCN_DOORS = (1..5).map { "cardoor$it" }
    private val HCN_LIGHTS = (0..2).map { "light$it" }

    /** La línea del reporte, o null si la pantalla no parece HCN (ni CarInfo ni ninguna de sus propiedades). */
    fun describe(context: Context): String? {
        val carInfo = versionOf(context, HCN_CARINFO)
        val doors = HCN_DOORS.map { it to property(HCN_PREFIX + it) }
        val lights = HCN_LIGHTS.map { it to property(HCN_PREFIX + it) }
        if (carInfo == null && (doors + lights).all { it.second.isNullOrEmpty() }) return null
        fun shown(values: List<Pair<String, String?>>) = values.joinToString(" ") { (k, v) ->
            "$k=" + when {
                v == null -> "?"
                v.isEmpty() -> "-"
                else -> v
            }
        }
        return "Caja CAN (HCN): CarInfo=${carInfo ?: "no"}; puertas: ${shown(doors)}; direccionales: ${shown(lights)} " +
            "(- = vacía o sin permiso para leerla)"
    }

    private fun versionOf(context: Context, pkg: String): String? = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg, 0)
        }
        info.versionName ?: "sí"
    }.getOrNull()

    /** `android.os.SystemProperties.get`: no es pública; por reflexión. "" si no existe o SELinux no deja; null si falla. */
    @SuppressLint("PrivateApi")
    private fun property(name: String): String? = runCatching {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, name) as String
    }.getOrNull()
}
