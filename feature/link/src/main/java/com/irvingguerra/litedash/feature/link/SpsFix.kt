package com.irvingguerra.litedash.feature.link

import java.io.ByteArrayOutputStream

/**
 * Reescribe el SPS de un video H.264 para que el decodificador muestre cada cuadro en cuanto llega (PROTOCOLO_LINK §5n):
 * pone en el VUI `bitstream_restriction` con `max_num_reorder_frames` = 0 y `max_dec_frame_buffering` = las referencias.
 * Sin eso, los decodificadores de MediaTek/Autochips llenan su búfer antes de soltar el primer cuadro (casi 1 s tarde con
 * la pantalla quieta). Es la técnica de Moonlight; StradaOS la usa igual (`docs/REVISION_PROYECCION_2026-12-05.md`).
 *
 * Todo lo demás del SPS se copia bit por bit. Un SPS que no se entiende se deja como venía (null).
 */
internal object SpsFix {
    /** NAL completo del SPS (encabezado de 1 byte + RBSP con bytes de emulación, sin código de inicio) → el ajustado o null. */
    fun rewrite(nal: ByteArray): ByteArray? = runCatching {
        if (nal.size < 4 || nal[0].toInt() and 0x1F != NAL_SPS) return null
        val reader = BitReader(unescape(nal, 1))
        val writer = BitWriter()
        copySps(reader, writer)
        writer.trailing()
        ByteArrayOutputStream(nal.size + 16).apply {
            write(nal[0].toInt())
            write(escape(writer.bytes()))
        }.toByteArray()
    }.getOrNull()

    /** Lo que se lee del SPS (lo usan las pruebas para revisar lo que deja [rewrite]). */
    class Info(val profile: Int, val level: Int, val width: Int, val height: Int, val refs: Int, val reorder: Int?, val buffering: Int?)

    fun read(nal: ByteArray): Info? = runCatching {
        if (nal.size < 4 || nal[0].toInt() and 0x1F != NAL_SPS) return null
        val parsed = Parsed()
        copySps(BitReader(unescape(nal, 1)), BitWriter(), parsed, fix = false)
        Info(parsed.profile, parsed.level, parsed.width, parsed.height, parsed.refs, parsed.reorder, parsed.buffering)
    }.getOrNull()

    private class Parsed {
        var profile = 0
        var level = 0
        var width = 0
        var height = 0
        var refs = 0
        var reorder: Int? = null
        var buffering: Int? = null
    }

    private fun copySps(r: BitReader, w: BitWriter, out: Parsed = Parsed(), fix: Boolean = true) {
        val profile = w.bits(r.bits(8), 8)
        w.bits(r.bits(8), 8)
        out.level = w.bits(r.bits(8), 8)
        out.profile = profile
        w.ue(r.ue()) // seq_parameter_set_id
        var chroma = 1
        if (profile in HIGH_PROFILES) {
            chroma = w.ue(r.ue())
            if (chroma == 3) w.bit(r.bit())
            w.ue(r.ue()) // bit_depth_luma_minus8
            w.ue(r.ue()) // bit_depth_chroma_minus8
            w.bit(r.bit()) // qpprime_y_zero_transform_bypass
            if (w.bit(r.bit()) == 1) {
                for (i in 0 until if (chroma == 3) 12 else 8) {
                    if (w.bit(r.bit()) == 1) copyScalingList(r, w, if (i < 6) 16 else 64)
                }
            }
        }
        w.ue(r.ue()) // log2_max_frame_num_minus4
        when (w.ue(r.ue())) { // pic_order_cnt_type
            0 -> w.ue(r.ue())
            1 -> {
                w.bit(r.bit())
                w.se(r.se())
                w.se(r.se())
                repeat(w.ue(r.ue())) { w.se(r.se()) }
            }
        }
        val refs = w.ue(r.ue())
        out.refs = refs
        w.bit(r.bit()) // gaps_in_frame_num_allowed
        val mbWide = w.ue(r.ue()) + 1
        val mapHigh = w.ue(r.ue()) + 1
        val frameOnly = w.bit(r.bit())
        if (frameOnly == 0) w.bit(r.bit())
        w.bit(r.bit()) // direct_8x8_inference
        var crop = IntArray(4)
        if (w.bit(r.bit()) == 1) crop = IntArray(4) { w.ue(r.ue()) }
        // Tamaño con el recorte (en 4:2:0, unidades de 2 pixeles).
        val unitX = if (chroma == 1 || chroma == 2) 2 else 1
        val unitY = (if (chroma == 1) 2 else 1) * (2 - frameOnly)
        out.width = mbWide * 16 - unitX * (crop[0] + crop[1])
        out.height = (2 - frameOnly) * mapHigh * 16 - unitY * (crop[2] + crop[3])
        val vui = r.bit()
        if (vui == 0) {
            if (!fix) return
            w.bit(1)
            // VUI vacío salvo la restricción: nada de aspecto, señal, tiempos ni HRD.
            repeat(VUI_FLAGS_BEFORE_TIMING) { w.bit(0) }
            w.bit(0) // timing_info_present
            w.bit(0) // nal_hrd
            w.bit(0) // vcl_hrd
            w.bit(0) // pic_struct_present
            writeRestriction(w, refs)
            return
        }
        w.bit(1)
        if (w.bit(r.bit()) == 1 && w.bits(r.bits(8), 8) == EXTENDED_SAR) {
            w.bits(r.bits(16), 16)
            w.bits(r.bits(16), 16)
        }
        if (w.bit(r.bit()) == 1) w.bit(r.bit()) // overscan
        if (w.bit(r.bit()) == 1) { // video_signal_type
            w.bits(r.bits(4), 4)
            if (w.bit(r.bit()) == 1) w.bits(r.bits(24), 24)
        }
        if (w.bit(r.bit()) == 1) { // chroma_loc
            w.ue(r.ue())
            w.ue(r.ue())
        }
        if (w.bit(r.bit()) == 1) { // timing
            w.bits(r.bits(32), 32)
            w.bits(r.bits(32), 32)
            w.bit(r.bit())
        }
        val nalHrd = w.bit(r.bit())
        if (nalHrd == 1) copyHrd(r, w)
        val vclHrd = w.bit(r.bit())
        if (vclHrd == 1) copyHrd(r, w)
        if (nalHrd == 1 || vclHrd == 1) w.bit(r.bit()) // low_delay_hrd
        w.bit(r.bit()) // pic_struct_present
        if (r.bit() == 1) {
            val motion = r.bit()
            val bytesDenom = r.ue()
            val bitsDenom = r.ue()
            val mvH = r.ue()
            val mvV = r.ue()
            out.reorder = r.ue()
            out.buffering = r.ue()
            if (!fix) return
            writeRestriction(w, refs, motion, bytesDenom, bitsDenom, mvH, mvV)
        } else {
            if (!fix) return
            writeRestriction(w, refs)
        }
    }

    private fun writeRestriction(w: BitWriter, refs: Int, motion: Int = 1, bytesDenom: Int = 2, bitsDenom: Int = 1, mvH: Int = 16, mvV: Int = 16) {
        w.bit(1)
        w.bit(motion)
        w.ue(bytesDenom)
        w.ue(bitsDenom)
        w.ue(mvH)
        w.ue(mvV)
        w.ue(0) // max_num_reorder_frames
        w.ue(maxOf(refs, 1)) // max_dec_frame_buffering ≥ referencias
    }

    private fun copyScalingList(r: BitReader, w: BitWriter, size: Int) {
        var last = 8
        var next = 8
        for (j in 0 until size) {
            if (next != 0) {
                val delta = w.se(r.se())
                next = (last + delta + 256) % 256
            }
            last = if (next == 0) last else next
        }
    }

    private fun copyHrd(r: BitReader, w: BitWriter) {
        val count = w.ue(r.ue()) + 1
        w.bits(r.bits(8), 8) // bit_rate_scale + cpb_size_scale
        repeat(count) {
            w.ue(r.ue())
            w.ue(r.ue())
            w.bit(r.bit())
        }
        w.bits(r.bits(20), 20) // cuatro largos de 5 bits
    }

    /** Quita los bytes de emulación (00 00 03 → 00 00) desde [from]. */
    fun unescape(data: ByteArray, from: Int = 0): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var zeros = 0
        for (i in from until data.size) {
            val b = data[i].toInt() and 0xFF
            if (zeros >= 2 && b == 3) {
                zeros = 0
                continue
            }
            out.write(b)
            zeros = if (b == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }

    /** Pone los bytes de emulación: después de 00 00, un byte ≤ 3 lleva un 03 antes. */
    fun escape(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size + 8)
        var zeros = 0
        for (byte in data) {
            val b = byte.toInt() and 0xFF
            if (zeros >= 2 && b <= 3) {
                out.write(3)
                zeros = 0
            }
            out.write(b)
            zeros = if (b == 0) zeros + 1 else 0
        }
        return out.toByteArray()
    }

    private class BitReader(private val data: ByteArray) {
        private var pos = 0

        fun bit(): Int {
            if (pos >= data.size * 8) throw IllegalStateException("SPS corto")
            val v = (data[pos ushr 3].toInt() ushr (7 - (pos and 7))) and 1
            pos++
            return v
        }

        fun bits(n: Int): Long {
            var v = 0L
            repeat(n) { v = (v shl 1) or bit().toLong() }
            return v
        }

        fun ue(): Int {
            var zeros = 0
            while (bit() == 0) if (++zeros > 31) throw IllegalStateException("ue largo")
            return ((1L shl zeros) - 1 + bits(zeros)).toInt()
        }

        fun se(): Int {
            val k = ue()
            return if (k and 1 == 1) (k + 1) / 2 else -(k / 2)
        }
    }

    private class BitWriter {
        private val out = ByteArrayOutputStream()
        private var current = 0
        private var count = 0

        fun bit(v: Int): Int {
            current = (current shl 1) or (v and 1)
            if (++count == 8) {
                out.write(current)
                current = 0
                count = 0
            }
            return v
        }

        fun bits(v: Long, n: Int): Int {
            for (i in n - 1 downTo 0) bit(((v ushr i) and 1).toInt())
            return v.toInt()
        }

        fun ue(v: Int): Int {
            val code = v.toLong() + 1
            val length = 64 - java.lang.Long.numberOfLeadingZeros(code)
            repeat(length - 1) { bit(0) }
            bits(code, length)
            return v
        }

        fun se(v: Int): Int {
            ue(if (v > 0) 2 * v - 1 else -2 * v)
            return v
        }

        /** rbsp_trailing_bits: un 1 y ceros hasta completar el byte. */
        fun trailing() {
            bit(1)
            while (count != 0) bit(0)
        }

        fun bytes(): ByteArray = out.toByteArray()
    }

    private const val NAL_SPS = 7
    private const val EXTENDED_SAR = 255
    /** aspect_ratio, overscan, video_signal_type y chroma_loc: cuatro banderas en cero. */
    private const val VUI_FLAGS_BEFORE_TIMING = 4
    private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
}
