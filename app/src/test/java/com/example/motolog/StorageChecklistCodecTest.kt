package com.example.motolog

import com.example.motolog.domain.maintenance.StorageChecklistCodec
import com.example.motolog.domain.maintenance.StoragePrepChecklist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageChecklistCodecTest {

    @Test
    fun encodeDecodeRoundTrip() {
        val checklist = StoragePrepChecklist(fuelStabilizer = true, batteryTender = false, tyreOverinflation = true)
        val decoded = StorageChecklistCodec.decode(StorageChecklistCodec.encode(checklist))
        assertEquals(checklist, decoded)
    }

    @Test
    fun decodeAllFalseByDefault() {
        val decoded = StorageChecklistCodec.decode("{\"fuelStabilizer\":false,\"batteryTender\":false,\"tyreOverinflation\":false}")
        assertEquals(StoragePrepChecklist(), decoded)
    }

    @Test
    fun decodeIsKeyBasedAndOrderIndependent() {
        val reordered = "{\n  \"tyreOverinflation\": true,\n  \"fuelStabilizer\": true ,\n  \"batteryTender\": false\n}"
        val decoded = StorageChecklistCodec.decode(reordered)
        assertTrue(decoded.fuelStabilizer)
        assertFalse(decoded.batteryTender)
        assertTrue(decoded.tyreOverinflation)
    }

    @Test
    fun decodeToleratesNullBlankAndGarbage() {
        assertEquals(StoragePrepChecklist(), StorageChecklistCodec.decode(null))
        assertEquals(StoragePrepChecklist(), StorageChecklistCodec.decode(""))
        assertEquals(StoragePrepChecklist(), StorageChecklistCodec.decode("not json at all"))
    }
}
