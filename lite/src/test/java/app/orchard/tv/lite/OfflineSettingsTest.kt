package app.orchard.tv.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineSettingsTest {

    @Test
    fun aerialScreensaverIsRemovedAndMigratesToPhotos() {
        assertTrue(ScreensaverMode.entries.none { it.key == "aerial" })
        assertEquals(ScreensaverMode.Photos, ScreensaverMode.of("aerial"))
        assertEquals(ScreensaverMode.Photos, ScreensaverMode.of(null))
        assertEquals(ScreensaverMode.Clock, ScreensaverMode.of("clock"))
        assertEquals(ScreensaverMode.Videos, ScreensaverMode.of("videos"))
    }

    @Test
    fun iconLibraryDefaultsOffAndBlocksNetworkCalls() {
        assertFalse(LiteSettings.iconLibrary)
        assertFalse(IconLibrary.refresh(setOf("com.example.app")))
        assertFalse(IconLibrary.fetch(IconLibrary.Choice("default", "p/example.png", "")))
    }

    @Test
    fun d2421DetectionAndVersionLabelSwitchDynamically() {
        assertTrue(SdmcMicrocast.isD2421Model("D2421", "DM8261", "DM8261_NEBULA"))
        assertFalse(SdmcMicrocast.isD2421Model("MiTV-MOOQ1", "anglee", "anglee"))
        assertFalse(SdmcMicrocast.isD2421Model(null, null, null))

        assertEquals("1.49 · Lite (Nebula Capsule II / D2421)", SdmcMicrocast.versionLabel("1.49", true))
        assertEquals("1.49 · Lite", SdmcMicrocast.versionLabel("1.49", false))
    }
}
