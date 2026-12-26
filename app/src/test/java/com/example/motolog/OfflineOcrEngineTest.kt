package com.example.motolog

import com.example.motolog.domain.ocr.OfflineOcrEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class OfflineOcrEngineTest {

    @Test
    fun readsVolumeAndTotalFromPumpDisplay() {
        val scan = OfflineOcrEngine.parseVisionText("PUMP 04\nLITRES: 12.50\nPRICE/L: 1.85\nTOTAL: 23.13")
        assertEquals(12.50, scan.detectedVolumeLiters!!, 0.001)
        assertEquals(23.13, scan.detectedTotalPrice!!, 0.001)
    }

    @Test
    fun readsOdometerFromCluster() {
        val scan = OfflineOcrEngine.parseVisionText("TRIP A\nODO 24890 km")
        assertEquals(24890.0, scan.detectedOdometer!!, 0.001)
    }
}

class ManifestTest {

    @Test
    fun neverAsksForBackgroundLocation() {
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("ACCESS_BACKGROUND_LOCATION"))
    }
}
