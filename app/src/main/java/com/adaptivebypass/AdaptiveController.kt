package com.adaptivebypass

/** Available modes requested by the user. */
enum class ChargingMode { AUTOMATIC, FORCE_BYPASS, NORMAL }

data class Thresholds(
    val cpuPercent: Int = 65,
    val gpuPercent: Int = 60,
    val highSeconds: Int = 15,
    val lowSeconds: Int = 60,
    val minBatteryPercent: Int = 20,
    val maxBatteryPercent: Int = 80,
    val warningTempC: Float = 38f,
    val sampleSeconds: Int = 3,
)

data class Sample(
    val chargerCompatible: Boolean,
    val cpuPercent: Int?,
    val gpuPercent: Int?,
    val foregroundRecognized: Boolean,
    val batteryPercent: Int?,
    val batteryTempC: Float?,
)

enum class DesiredPowerPath { NORMAL_CHARGING, BYPASS }

/** Pure state logic. Bypass is only requested when observable safety prerequisites hold. */
class AdaptiveController(private val thresholds: Thresholds = Thresholds()) {
    private var highSince: Long? = null
    private var lowSince: Long? = null
    var desired: DesiredPowerPath = DesiredPowerPath.NORMAL_CHARGING
        private set

    fun update(mode: ChargingMode, sample: Sample, nowMs: Long): DesiredPowerPath {
        val safe = sample.chargerCompatible &&
            (sample.batteryPercent == null || sample.batteryPercent >= thresholds.minBatteryPercent) &&
            (sample.batteryPercent == null || sample.batteryPercent < thresholds.maxBatteryPercent) &&
            (sample.batteryTempC == null || sample.batteryTempC < thresholds.warningTempC)
        if (!safe || mode == ChargingMode.NORMAL) {
            desired = DesiredPowerPath.NORMAL_CHARGING
            highSince = null; lowSince = null
            return desired
        }
        if (mode == ChargingMode.FORCE_BYPASS) {
            desired = DesiredPowerPath.BYPASS
            return desired
        }

        val busy = (sample.cpuPercent != null && sample.cpuPercent >= thresholds.cpuPercent) ||
            (sample.gpuPercent != null && sample.gpuPercent >= thresholds.gpuPercent) || sample.foregroundRecognized
        if (busy) {
            lowSince = null
            if (highSince == null) highSince = nowMs
            if (nowMs - highSince!! >= thresholds.highSeconds * 1000L) desired = DesiredPowerPath.BYPASS
        } else {
            highSince = null
            if (lowSince == null) lowSince = nowMs
            if (nowMs - lowSince!! >= thresholds.lowSeconds * 1000L) desired = DesiredPowerPath.NORMAL_CHARGING
        }
        return desired
    }
}

interface PowerPathBackend {
    val verified: Boolean
    val description: String
    fun request(path: DesiredPowerPath): Result<Unit>
    fun restore(): Result<Unit>
}

/** No write path is enabled until the S22 interface and semantics are verified on-device. */
class UnverifiedPowerPathBackend : PowerPathBackend {
    override val verified = false
    override val description = "Hardware bypass interface not verified for this device"
    override fun request(path: DesiredPowerPath) = if (path == DesiredPowerPath.NORMAL_CHARGING) Result.success(Unit)
        else Result.failure(UnsupportedOperationException(description))
    override fun restore() = Result.success(Unit)
}
