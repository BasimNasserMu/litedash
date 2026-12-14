package com.irvingguerra.litedash.core.ui

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas

/**
 * El canto doblado del cristal ([refracted]) en la GPU: la misma cuenta, pixel por pixel, pero en cada cuadro y con
 * la posición de AHORA. Así el vidrio queda bien mientras se mueve (deslizar la página, arrastrar al acomodar, abrir y
 * cerrar): antes el fondo doblado se calculaba quieto y, al moverse, la tarjeta se llevaba ese pedazo de fondo.
 * Android 13+ (RuntimeShader); antes, [refracted] en la CPU. Uno por tarjeta (sus valores cambian en cada cuadro).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class GlassLens(b: CardBackdrop) {
    private val shader = RuntimeShader(SKSL)
    private val paint = Paint()
    private val blurW = b.image.width.toFloat()
    private val blurH = b.image.height.toFloat()
    private val sharpW: Float
    private val sharpH: Float
    private val hasSharp: Boolean

    init {
        val blurred = BitmapShader(b.image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        val fine = b.sharpBitmap
        hasSharp = fine != null
        sharpW = fine?.width?.toFloat() ?: blurW
        sharpH = fine?.height?.toFloat() ?: blurH
        val sharp = if (fine != null) {
            BitmapShader(fine, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        } else blurred
        shader.setInputShader("blurred", blurred)
        shader.setInputShader("sharp", sharp)
        shader.setFloatUniform("hasSharp", if (hasSharp) 1f else 0f)
        shader.setFloatUniform("clearMix", GLASS_CLEAR)
        shader.setFloatUniform("lensClear", LENS_CLEAR)
        shader.setFloatUniform("dispersion", LENS_DISPERSION)
        shader.setFloatUniform("grain", GRAIN / 255f)
        // Los de cada cuadro también, una vez aquí: si alguno no existe falla al crear (y queda la CPU), no al dibujar.
        shader.setFloatUniform("size", 1f, 1f)
        shader.setFloatUniform("at", 0f, 0f)
        shader.setFloatUniform("blurMap", 1f, 0f, 0f)
        shader.setFloatUniform("sharpMap", 1f, 0f, 0f)
        for (name in listOf("radius", "reach", "fade", "shove", "shade", "innerAlpha")) shader.setFloatUniform(name, 0f)
        paint.shader = shader
    }

    /**
     * Pinta el fondo doblado de una tarjeta de este tamaño que está en [at] de una ventana de [root]. Los mismos
     * valores que recibe [refracted]: esquinas [radius], canto [depth], empuje [push], sombra interior [inner]/[innerAlpha].
     */
    fun draw(scope: DrawScope, at: Offset, root: Size, radius: Float, depth: Float, push: Float, inner: Float, innerAlpha: Float) = with(scope) {
        val halfW = size.width / 2
        val halfH = size.height / 2
        val reach = depth.coerceAtMost(minOf(halfW, halfH))
        val cover = maxOf(root.width / blurW, root.height / blurH)
        val fineCover = maxOf(root.width / sharpW, root.height / sharpH)
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("at", at.x, at.y)
        shader.setFloatUniform("blurMap", cover, (root.width - blurW * cover) / 2, (root.height - blurH * cover) / 2)
        shader.setFloatUniform("sharpMap", fineCover, (root.width - sharpW * fineCover) / 2, (root.height - sharpH * fineCover) / 2)
        shader.setFloatUniform("radius", radius.coerceAtMost(minOf(halfW, halfH)))
        shader.setFloatUniform("reach", reach)
        shader.setFloatUniform("fade", (depth * LENS_FADE).coerceAtMost(minOf(halfW, halfH)).coerceAtLeast(reach))
        shader.setFloatUniform("shove", minOf(push, reach * LENS_BEND))
        shader.setFloatUniform("shade", inner.coerceAtLeast(1f))
        shader.setFloatUniform("innerAlpha", innerAlpha)
        // El pincel lee el shader al dibujar: cada tarjeta graba los valores de este momento.
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }

    private companion object {
        /** [refracted] tal cual, en AGSL (ver allá qué hace cada paso). */
        const val SKSL = """
uniform shader blurred;
uniform shader sharp;
uniform float2 size;
uniform float2 at;
uniform float3 blurMap;
uniform float3 sharpMap;
uniform float hasSharp;
uniform float radius;
uniform float reach;
uniform float fade;
uniform float shove;
uniform float shade;
uniform float innerAlpha;
uniform float clearMix;
uniform float lensClear;
uniform float dispersion;
uniform float grain;

float3 blurAt(float2 p) { return float3(blurred.eval((at + p - blurMap.yz) / blurMap.x).rgb); }
float3 sharpAt(float2 p) { return float3(sharp.eval((at + p - sharpMap.yz) / sharpMap.x).rgb); }

half4 main(float2 p) {
    float2 mid = size * 0.5;
    float2 q = abs(p - mid) - (mid - radius);
    float inside;
    float2 n = float2(0.0);
    if (q.x > 0.0 && q.y > 0.0) {
        float len = max(length(q), 0.001);
        inside = radius - len;
        n = q / len;
    } else if (q.x > q.y) {
        inside = radius - q.x;
        n = float2(1.0, 0.0);
    } else {
        inside = radius - q.y;
        n = float2(0.0, 1.0);
    }
    float3 color = blurAt(p);
    if (hasSharp > 0.5) color = mix(color, sharpAt(p), clearMix);
    if (inside < fade) {
        float slope = 0.0;
        if (inside < reach) {
            float t = floor(clamp(inside / reach, 0.0, 1.0) * 63.0) / 63.0;
            slope = (1.0 - t) * (1.0 - t);
        }
        float2 side = float2(p.x < mid.x ? -1.0 : 1.0, p.y < mid.y ? -1.0 : 1.0);
        float2 d = -side * n * shove * slope;
        float3 bent;
        if (hasSharp > 0.5) {
            float spread = dispersion * slope;
            bent = float3(sharpAt(p + d * (1.0 - spread)).r, sharpAt(p + d).g, sharpAt(p + d * (1.0 + spread)).b);
        } else {
            bent = blurAt(p + d);
        }
        float clear = 1.0 - smoothstep(lensClear, 1.0, clamp(inside / fade, 0.0, 1.0));
        color = mix(color, bent, clear * clear);
    }
    if (inside < shade) {
        float t = 1.0 - clamp(inside / shade, 0.0, 1.0);
        color = mix(color, float3(0.0), innerAlpha * t * t);
    }
    float noise = fract(sin(dot(floor(p), float2(12.9898, 78.233))) * 43758.5453);
    color += (noise * 2.0 - 1.0) * grain;
    return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
}
"""
    }
}
