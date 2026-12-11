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
}
