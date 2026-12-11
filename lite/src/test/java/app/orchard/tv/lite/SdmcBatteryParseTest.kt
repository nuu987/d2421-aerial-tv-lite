package app.orchard.tv.lite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SdmcBatteryParseTest {

    @Test
    fun parseWidgetTitleHandlesDischargingChargingAndInvalid() {
        assertEquals(SdmcMicrocast.WidgetState(0, false), SdmcMicrocast.parseWidgetTitle("0"))
        assertEquals(SdmcMicrocast.WidgetState(78, false), SdmcMicrocast.parseWidgetTitle("78"))
        assertEquals(SdmcMicrocast.WidgetState(100, false), SdmcMicrocast.parseWidgetTitle(" 100 "))
        assertEquals(SdmcMicrocast.WidgetState(-1, true), SdmcMicrocast.parseWidgetTitle("charging"))
        assertEquals(SdmcMicrocast.WidgetState(-1, true), SdmcMicrocast.parseWidgetTitle("CHARGING"))

        assertNull(SdmcMicrocast.parseWidgetTitle("-1"))
        assertNull(SdmcMicrocast.parseWidgetTitle("1000"))
        assertNull(SdmcMicrocast.parseWidgetTitle(""))
        assertNull(SdmcMicrocast.parseWidgetTitle("   "))
        assertNull(SdmcMicrocast.parseWidgetTitle(null))
        assertNull(SdmcMicrocast.parseWidgetTitle("unknown"))
    }

    @Test
    fun parseCapacityResponseHandlesValidAndInvalid() {
        assertEquals(0, SdmcMicrocast.parseCapacityResponse("0"))
        assertEquals(42, SdmcMicrocast.parseCapacityResponse("42"))
        assertEquals(100, SdmcMicrocast.parseCapacityResponse(" 100 "))

        assertNull(SdmcMicrocast.parseCapacityResponse("-1"))
        assertNull(SdmcMicrocast.parseCapacityResponse("101"))
        assertNull(SdmcMicrocast.parseCapacityResponse("1000"))
        assertNull(SdmcMicrocast.parseCapacityResponse(""))
        assertNull(SdmcMicrocast.parseCapacityResponse(null))
        assertNull(SdmcMicrocast.parseCapacityResponse("err"))
    }
}
