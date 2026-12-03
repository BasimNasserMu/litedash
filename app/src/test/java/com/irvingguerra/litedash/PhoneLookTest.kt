package com.irvingguerra.litedash

import com.irvingguerra.litedash.core.ui.CardBorder
import com.irvingguerra.litedash.core.ui.CardStyle
import com.irvingguerra.litedash.core.ui.GlassDepth
import com.irvingguerra.litedash.core.ui.MIN_OPACITY
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLookTest {
    @Test
    fun onlyWhatComesAndMakesSenseIsChanged() {
        assertEquals(PhoneLookEdit(), PhoneLookEdit.parse(JSONObject().put("t", "setLook")))
        val edit = PhoneLookEdit.parse(
            JSONObject().put("theme", "light").put("accent", "3ddbb4").put("cards", "").put("glass", false).put("solid", 0.25)
                .put("depth", "thick").put("design", "emerald").put("page", 2),
        )
        assertEquals(ThemeMode.LIGHT, edit.theme)
        assertEquals(0xFF3DDBB4.toInt(), edit.accent)
        assertFalse(edit.accentNone)
        // "" = regresar al color del tema.
        assertNull(edit.cards)
        assertTrue(edit.cardsNone)
        assertEquals(false, edit.glass)
        assertEquals(0.25, edit.solid!!, 0.0)
        assertEquals(GlassDepth.THICK, edit.depth)
        assertEquals("emerald", edit.design)
        assertEquals(2, edit.page)
    }

    @Test
    fun whatIsNotUnderstoodIsLeftAlone() {
        val edit = PhoneLookEdit.parse(
            JSONObject().put("theme", "neon").put("accent", "rojo").put("style", "mate").put("border", "doble").put("borderColor", "verde").put("solid", 3).put("depth", "enorme").put("page", -1)
                .put("design", "x".repeat(80)),
        )
        assertEquals(PhoneLookEdit(), edit)
    }

    @Test
    fun theOpacityControlGoesAndComesBack() {
        assertEquals(0.0, solidOf(MIN_OPACITY), 0.0)
        assertEquals(1.0, solidOf(1f), 0.0)
        assertEquals(0.5, solidOf(opacityOf(0.5)), 0.0)
        assertEquals(MIN_OPACITY, opacityOf(-4.0), 0f)
        val look = PhoneLook("dark", "", "7A3FE0", true, "frosted", "thick", "", 0.5, "medium", "neon", listOf(PhoneDesign("neon", "Neón")), 0, 2).json()
        assertEquals("7A3FE0", look.getString("cards"))
        assertEquals("Neón", look.getJSONArray("designs").getJSONObject(0).getString("name"))
        assertEquals(2, look.getInt("pages"))
        // Lo nuevo va junto a `glass` (los celulares viejos lo siguen leyendo).
        assertTrue(look.getBoolean("glass"))
        assertEquals("frosted", look.getString("style"))
        assertEquals("thick", look.getString("border"))
        assertEquals("", look.getString("borderColor"))
    }

    @Test
    fun frostedCardsAndTheBorderComeFromTheNewPhone() {
        val edit = PhoneLookEdit.parse(
            JSONObject().put("glass", true).put("style", "frosted").put("border", "thick").put("borderColor", "3DDBB4"),
        )
        assertEquals(true, edit.glass)
        assertEquals(CardStyle.FROSTED, edit.style)
        assertEquals(CardBorder.THICK, edit.border)
        assertEquals(0xFF3DDBB4.toInt(), edit.borderColor)
        assertFalse(edit.borderColorNone)
        // "" = el color de la interfaz.
        val back = PhoneLookEdit.parse(JSONObject().put("border", "none").put("borderColor", ""))
        assertEquals(CardBorder.NONE, back.border)
        assertNull(back.borderColor)
        assertTrue(back.borderColorNone)
        // Un celular viejo no manda nada de esto.
        assertNull(PhoneLookEdit.parse(JSONObject().put("glass", true)).style)
    }
}
