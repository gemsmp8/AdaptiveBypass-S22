package com.adaptivebypass

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveControllerTest {
    private val busy = Sample(true, 70, 10, false, 55, 32f)
    private val light = Sample(true, 10, 10, false, 55, 32f)

    @Test fun highLoadRequiresSustainedDuration() {
        val controller = AdaptiveController()
        assertEquals(DesiredPowerPath.NORMAL_CHARGING, controller.update(ChargingMode.AUTOMATIC, busy, 0))
        assertEquals(DesiredPowerPath.BYPASS, controller.update(ChargingMode.AUTOMATIC, busy, 15_000))
    }

    @Test fun lowLoadRequiresSustainedDurationToRestore() {
        val controller = AdaptiveController()
        controller.update(ChargingMode.AUTOMATIC, busy, 0)
        controller.update(ChargingMode.AUTOMATIC, busy, 15_000)
        assertEquals(DesiredPowerPath.BYPASS, controller.update(ChargingMode.AUTOMATIC, light, 16_000))
        assertEquals(DesiredPowerPath.NORMAL_CHARGING, controller.update(ChargingMode.AUTOMATIC, light, 76_000))
    }

    @Test fun unsafeOrIncompatibleStateImmediatelyRestoresNormalPath() {
        val controller = AdaptiveController()
        controller.update(ChargingMode.AUTOMATIC, busy, 0)
        controller.update(ChargingMode.AUTOMATIC, busy, 15_000)
        assertEquals(DesiredPowerPath.NORMAL_CHARGING, controller.update(ChargingMode.AUTOMATIC, busy.copy(chargerCompatible = false), 16_000))
        assertEquals(DesiredPowerPath.NORMAL_CHARGING, controller.update(ChargingMode.FORCE_BYPASS, busy.copy(batteryTempC = 39f), 17_000))
    }

    @Test fun normalModeNeverRequestsBypass() {
        assertEquals(DesiredPowerPath.NORMAL_CHARGING, AdaptiveController().update(ChargingMode.NORMAL, busy, 0))
    }
}
