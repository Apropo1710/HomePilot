package de.homepilot.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BambuFilamentColorsTest {
    private val sample = """
        {"data":[
          {"fila_id":"GFA00","fila_type":"PLA Basic","fila_color_name":{"de":"Mistelzweig-Grün","en":"Mistletoe Green"},"fila_color":["#3F8E43FF"]},
          {"fila_id":"GFA05","fila_type":"PLA Silk","fila_color_name":{"de":"Blau-Mix","en":"Blue Mix"},"fila_color":["#0047BBFF","#FFFFFFFF"]},
          {"fila_id":"GFA05","fila_type":"PLA Silk","fila_color_name":{"de":"Blau","en":"Blue"},"fila_color":["#0047BBFF"]},
          {"fila_id":"GFA01","fila_type":"PLA Matte","fila_color_name":{"en":"Charcoal"},"fila_color":["#000000FF"]}
        ]}
    """.trimIndent()

    @Test
    fun findsOfficialGermanName() {
        val table = BambuFilamentColors.parse(sample)
        assertEquals(BambuFilamentColor("Mistelzweig-Grün", "PLA Basic"), BambuFilamentColors.lookup(table, "GFA00", "3F8E43FF"))
        assertEquals("Charcoal", BambuFilamentColors.lookup(table, "GFA01", "#000000")?.name)
    }

    @Test
    fun prefersSingleColorEntry() {
        val table = BambuFilamentColors.parse(sample)
        assertEquals("Blau", BambuFilamentColors.lookup(table, "GFA05", "0047BBFF")?.name)
    }

    @Test
    fun unknownFilamentHasNoName() {
        val table = BambuFilamentColors.parse(sample)
        assertNull(BambuFilamentColors.lookup(table, "GFL99", "3F8E43FF"))
        assertNull(BambuFilamentColors.lookup(table, null, "3F8E43FF"))
        assertNull(BambuFilamentColors.lookup(table, "GFA00", ""))
    }
}
