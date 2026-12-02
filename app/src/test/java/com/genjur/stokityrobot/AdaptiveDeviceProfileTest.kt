package com.genjur.stokityrobot

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveDeviceProfileTest {
    @Test fun lowRamDevicesUseSmallerCaptureLimit() {
        assertEquals(1440, AdaptiveDeviceProfile.maxCaptureDimension(true, 512))
        assertEquals(1440, AdaptiveDeviceProfile.maxCaptureDimension(false, 192))
    }

    @Test fun regularDevicesCanUseHigherCaptureLimit() {
        assertEquals(1920, AdaptiveDeviceProfile.maxCaptureDimension(false, 256))
    }

    @Test fun portraitCapturePreservesAspectRatioWithinLimit() {
        val size = AdaptiveDeviceProfile.captureSize(1080, 2400, 1440)
        assertEquals(648, size.width)
        assertEquals(1440, size.height)
    }

    @Test fun landscapeCapturePreservesAspectRatioWithinLimit() {
        val size = AdaptiveDeviceProfile.captureSize(2400, 1080, 1920)
        assertEquals(1920, size.width)
        assertEquals(864, size.height)
    }

    @Test fun smallCaptureIsNotUpscaled() {
        val size = AdaptiveDeviceProfile.captureSize(720, 1280, 1920)
        assertEquals(720, size.width)
        assertEquals(1280, size.height)
    }
}
