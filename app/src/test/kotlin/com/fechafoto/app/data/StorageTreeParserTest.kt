package com.fechafoto.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTreeParserTest {

    @Test
    fun parseExternalStorageTreeId_parsesPrimaryFolder() {
        val parsed = StorageTreeParser.parseExternalStorageTreeId("primary:DCIM/Camera")
        assertTrue(parsed != null)
        assertEquals("primary", parsed!!.volumeId)
        assertTrue(parsed.isPrimary)
        assertEquals("DCIM/Camera", parsed.relativePath)
        assertEquals("Almacenamiento interno / DCIM / Camera", parsed.displayLabel)
    }

    @Test
    fun parseExternalStorageTreeId_parsesPrimaryRoot() {
        val parsed = StorageTreeParser.parseExternalStorageTreeId("primary:")
        assertTrue(parsed != null)
        assertEquals("", parsed!!.relativePath)
        assertEquals("Almacenamiento interno", parsed.displayLabel)
    }

    @Test
    fun parseExternalStorageTreeId_parsesSdCardFolder() {
        val parsed = StorageTreeParser.parseExternalStorageTreeId("1A2B-3C4D:DCIM/Camera")
        assertTrue(parsed != null)
        assertEquals("1A2B-3C4D", parsed!!.volumeId)
        assertFalse(parsed.isPrimary)
        assertEquals("DCIM/Camera", parsed.relativePath)
        assertEquals("Tarjeta SD (1A2B-3C4D) / DCIM / Camera", parsed.displayLabel)
    }

    @Test
    fun parseExternalStorageTreeId_rejectsInvalid() {
        assertNull(StorageTreeParser.parseExternalStorageTreeId(null))
        assertNull(StorageTreeParser.parseExternalStorageTreeId(""))
        assertNull(StorageTreeParser.parseExternalStorageTreeId("no-colon"))
        assertNull(StorageTreeParser.parseExternalStorageTreeId(":DCIM"))
    }
}
