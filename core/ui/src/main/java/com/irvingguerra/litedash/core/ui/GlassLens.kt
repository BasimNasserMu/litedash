package com.irvingguerra.litedash.core.ui

import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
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
    private val shader = RuntimeShader(WALLPAPER_SKSL)
    private val paint = Paint()
    private val blurW = b.image.width.toFloat()
    private val blurH = b.image.height.toFloat()
    private val sharpW: Float
    private val sharpH: Float

    init {
        val blurred = BitmapShader(b.image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            .apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        val fine = b.sharpBitmap
        sharpW = fine?.width?.toFloat() ?: blurW
        sharpH = fine?.height?.toFloat() ?: blurH
        val sharp = if (fine != null) {
            BitmapShader(fine, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }
        } else blurred
        shader.setInputShader("blurred", blurred)
        shader.setInputShader("sharp", sharp)
        shader.setFloatUniform("hasSharp", if (fine != null) 1f else 0f)
        shader.setFloatUniform("clearMix", GLASS_CLEAR)
        // Los de cada cuadro también, una vez aquí: si alguno no existe falla al crear (y queda la CPU), no al dibujar.
        shader.setFloatUniform("at", 0f, 0f)
        shader.setFloatUniform("blurMap", 1f, 0f, 0f)
        shader.setFloatUniform("sharpMap", 1f, 0f, 0f)
        setFixed(shader)
        setGeometry(shader, Size(1f, 1f), 0f, 0f, 0f, 0f, 0f)
        paint.shader = shader
    }

    /**
     * Pinta el fondo doblado de una tarjeta de este tamaño que está en [at] de una ventana de [root]. Los mismos
     * valores que recibe [refracted]: esquinas [radius], canto [depth], empuje [push], sombra interior [inner]/[innerAlpha].
     */
    fun draw(scope: DrawScope, at: Offset, root: Size, radius: Float, depth: Float, push: Float, inner: Float, innerAlpha: Float) = with(scope) {
        val cover = maxOf(root.width / blurW, root.height / blurH)
        val fineCover = maxOf(root.width / sharpW, root.height / sharpH)
        shader.setFloatUniform("at", at.x, at.y)
        shader.setFloatUniform("blurMap", cover, (root.width - blurW * cover) / 2, (root.height - blurH * cover) / 2)
        shader.setFloatUniform("sharpMap", fineCover, (root.width - sharpW * fineCover) / 2, (root.height - sharpH * fineCover) / 2)
        setGeometry(shader, size, radius, depth, push, inner, innerAlpha)
        // El pincel lee el shader al dibujar: cada tarjeta graba los valores de este momento.
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
    }
}

/**
 * El mismo cristal sobre lo que de verdad hay detrás ([GlassBackdrop]: tu fondo Y los widgets que pasan por debajo),
 * como efecto de una capa que ya trae ese contenido en su lugar. Solo depende del tamaño y la forma: el efecto se
 * rehace al cambiar esos, no en cada cuadro.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal class LiveLens {
    private val shader = RuntimeShader(LIVE_SKSL)
    private var key: List<Float>? = null
    private var effect: RenderEffect? = null

    init {
        setFixed(shader)
        setGeometry(shader, Size(1f, 1f), 0f, 0f, 0f, 0f, 0f)
    }

    fun effect(size: Size, radius: Float, depth: Float, push: Float, inner: Float, innerAlpha: Float): RenderEffect {
        val k = listOf(size.width, size.height, radius, depth, push, inner, innerAlpha)
        effect?.takeIf { k == key }?.let { return it }
        setGeometry(shader, size, radius, depth, push, inner, innerAlpha)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect().also {
            effect = it
            key = k
        }
    }
}

/** Lo que no cambia de un cristal a otro. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun setFixed(shader: RuntimeShader) {
    shader.setFloatUniform("lensClear", LENS_CLEAR)
    shader.setFloatUniform("dispersion", LENS_DISPERSION)
    shader.setFloatUniform("grain", GRAIN / 255f)
}

/** La forma del cristal y su canto, como los recibe [refracted]. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun setGeometry(shader: RuntimeShader, size: Size, radius: Float, depth: Float, push: Float, inner: Float, innerAlpha: Float) {
    val half = minOf(size.width, size.height) / 2
    val r = radius.coerceAtMost(half)
    val reach = depth.coerceAtMost(half)
    shader.setFloatUniform("size", size.width, size.height)
    shader.setFloatUniform("radius", r)
    // Hacia dónde empuja el canto: desde una esquina al menos tan redonda como el canto es ancho. Con la de verdad (más
    // chica que el canto) la dirección cambiaba de golpe en la diagonal y se veía una costura en cada esquina.
    shader.setFloatUniform("lensRadius", maxOf(r, reach).coerceAtMost(half))
    shader.setFloatUniform("reach", reach.coerceAtLeast(0.001f))
    shader.setFloatUniform("fade", (depth * LENS_FADE).coerceAtMost(half).coerceAtLeast(reach).coerceAtLeast(0.001f))
    shader.setFloatUniform("shove", minOf(push, reach * LENS_BEND))
    shader.setFloatUniform("shade", inner.coerceAtLeast(1f))
    shader.setFloatUniform("innerAlpha", innerAlpha)
}

/**
 * [refracted] en AGSL (ver allá qué hace cada paso), con dos cambios que en la GPU se notan: la compresión del canto
 * es continua (los 64 escalones de [LENS_PROFILE], a tamaño completo, se veían como anillos en las puntas redondas de
 * la barra) y la dirección del empuje sale de una esquina suavizada (`lensRadius`). [blurAt]/[sharpAt] los pone cada uso.
 */
private const val LENS_BODY = """
uniform float2 size;
uniform float radius;
uniform float lensRadius;
uniform float reach;
uniform float fade;
uniform float shove;
uniform float shade;
uniform float innerAlpha;
uniform float lensClear;
uniform float dispersion;
uniform float grain;

half4 main(float2 p) {
    float2 mid = size * 0.5;
    float2 q = abs(p - mid) - (mid - radius);
    float inside = (q.x > 0.0 && q.y > 0.0) ? radius - length(q) : radius - max(q.x, q.y);
    float2 k = abs(p - mid) - (mid - lensRadius);
    float2 n;
    if (k.x > 0.0 && k.y > 0.0) {
        n = k / max(length(k), 0.001);
    } else if (k.x > k.y) {
        n = float2(1.0, 0.0);
    } else {
        n = float2(0.0, 1.0);
    }
    float3 color = blurAt(p);
    if (hasSharp > 0.5) color = mix(color, sharpAt(p), clearMix);
    if (inside < fade) {
        float t = clamp(inside / reach, 0.0, 1.0);
        float slope = (1.0 - t) * (1.0 - t);
        float2 side = float2(p.x < mid.x ? -1.0 : 1.0, p.y < mid.y ? -1.0 : 1.0);
        float2 d = -side * n * shove * slope;
        float spread = dispersion * slope;
        float3 bent = (hasSharp > 0.5)
            ? float3(sharpAt(p + d * (1.0 - spread)).r, sharpAt(p + d).g, sharpAt(p + d * (1.0 + spread)).b)
            : blurAt(p + d);
        float clear = 1.0 - smoothstep(lensClear, 1.0, clamp(inside / fade, 0.0, 1.0));
        color = mix(color, bent, clear * clear);
    }
    if (inside < shade) {
        float s = 1.0 - clamp(inside / shade, 0.0, 1.0);
        color = mix(color, float3(0.0), innerAlpha * s * s);
    }
    float noise = fract(sin(dot(floor(p), float2(12.9898, 78.233))) * 43758.5453);
    color += (noise * 2.0 - 1.0) * grain;
    return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
}
"""

/** Sobre tu fondo: la copia desenfocada y la nítida, cubriendo la ventana; la tarjeta está en `at`. */
private const val WALLPAPER_SKSL = """
uniform shader blurred;
uniform shader sharp;
uniform float2 at;
uniform float3 blurMap;
uniform float3 sharpMap;
uniform float hasSharp;
uniform float clearMix;

float3 blurAt(float2 p) { return float3(blurred.eval((at + p - blurMap.yz) / blurMap.x).rgb); }
float3 sharpAt(float2 p) { return float3(sharp.eval((at + p - sharpMap.yz) / sharpMap.x).rgb); }
""" + LENS_BODY

/** Sobre lo que hay detrás, ya dibujado en su lugar en la capa (`content`): se ve tal cual, nítido. */
private const val LIVE_SKSL = """
uniform shader content;
const float hasSharp = 1.0;
const float clearMix = 1.0;

float3 sharpAt(float2 p) { return float3(content.eval(p).rgb); }
float3 blurAt(float2 p) { return sharpAt(p); }
""" + LENS_BODY
