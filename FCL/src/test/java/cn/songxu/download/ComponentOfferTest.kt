package cn.songxu.download

import org.junit.Assert.*
import org.junit.Test

class ComponentOfferTest {
    private val update = ComponentOffer("0.4.37", 1401, "a".repeat(64), 3_873_154L)

    @Test fun automaticDownloadRequiresUnmeteredWifi() {
        assertFalse(update.canDownload(false, null))
        assertTrue(update.canDownload(true, null))
        assertTrue(update.copy(bytes=0L).canDownload(false, null))
    }

    @Test fun oneApprovalCannotCoverAnotherPayload() {
        assertTrue(update.canDownload(false, update.copy()))
        assertFalse(update.canDownload(false, update.copy(version="0.4.38")))
        assertFalse(update.canDownload(false, update.copy(code=1402)))
        assertFalse(update.canDownload(false, update.copy(digest="b".repeat(64))))
        assertFalse(update.canDownload(false, update.copy(bytes=100L)))
        assertFalse(update.canDownload(false, null))
    }

    @Test fun storageBudgetCountsOnlyUncachedBlocks() {
        val apk = 30_711_614L
        val libs = 61_472_168L
        val margin = 4_194_304L
        assertEquals(apk + libs + margin + update.bytes, update.requiredSpace(apk, libs))
        assertEquals(apk + libs + margin, update.copy(bytes=0L).requiredSpace(apk, libs))
    }

    @Test fun downloadEstimateUsesDecimalUnits() {
        assertEquals("3.9 MB", update.sizeLabel)
        assertEquals("1 KB", update.copy(bytes=1L).sizeLabel)
        assertEquals("1.0 MB", update.copy(bytes=1_000_000L).sizeLabel)
    }
}
