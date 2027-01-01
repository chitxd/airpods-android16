package com.airbattery.app.bluetooth.aap

import com.airbattery.app.model.AirPodsModel
import com.airbattery.app.model.AirPodsStatus
import com.airbattery.app.model.BatterySource
import com.airbattery.app.model.CaseBattery
import com.airbattery.app.model.PodBattery

/**
 * Combines direct AAP L2CAP (1% exact battery, live ear detection, ANC) with BLE 0x004C
 * beacon data (RSSI, lid state, model ID). AAP takes priority whenever valid readings exist.
 */
object AirPodsStatusMerger {
    fun merge(
        aapSnapshot: AapSessionSnapshot?,
        bleStatus: AirPodsStatus?,
        connectedAddress: String?
    ): AirPodsStatus? {
        if (aapSnapshot != null && aapSnapshot.hasAnyBattery) {
            val leftLevel = aapSnapshot.leftBattery?.levelPercent
                ?: aapSnapshot.singleBattery?.levelPercent
                ?: bleStatus?.left?.levelPercent
            val rightLevel = aapSnapshot.rightBattery?.levelPercent
                ?: aapSnapshot.singleBattery?.levelPercent
                ?: bleStatus?.right?.levelPercent
            val caseLevel = aapSnapshot.caseBattery?.levelPercent
                ?: bleStatus?.caseBattery?.levelPercent

            val leftCharging = aapSnapshot.leftBattery?.isCharging
                ?: aapSnapshot.singleBattery?.isCharging
                ?: bleStatus?.left?.isCharging
                ?: false
            val rightCharging = aapSnapshot.rightBattery?.isCharging
                ?: aapSnapshot.singleBattery?.isCharging
                ?: bleStatus?.right?.isCharging
                ?: false
            val caseCharging = aapSnapshot.caseBattery?.isCharging
                ?: bleStatus?.caseBattery?.isCharging
                ?: false
            val caseCached = if (aapSnapshot.caseBattery != null) {
                aapSnapshot.caseCached
            } else {
                bleStatus?.caseBattery?.isCached ?: false
            }

            val leftInEar = when (aapSnapshot.leftPlacement) {
                AapPodPlacement.IN_EAR -> true
                AapPodPlacement.NOT_IN_EAR, AapPodPlacement.IN_CASE -> false
                AapPodPlacement.DISCONNECTED -> bleStatus?.left?.isInEar ?: false
            }
            val rightInEar = when (aapSnapshot.rightPlacement) {
                AapPodPlacement.IN_EAR -> true
                AapPodPlacement.NOT_IN_EAR, AapPodPlacement.IN_CASE -> false
                AapPodPlacement.DISCONNECTED -> bleStatus?.right?.isInEar ?: false
            }

            val model = bleStatus?.model ?: AirPodsModel.AIRPODS_PRO_1
            val rawModelId = bleStatus?.rawModelId ?: AirPodsModel.AIRPODS_PRO_1.modelId

            return AirPodsStatus(
                model = model,
                rawModelId = rawModelId,
                left = PodBattery(leftLevel, leftCharging, leftInEar),
                right = PodBattery(rightLevel, rightCharging, rightInEar),
                caseBattery = CaseBattery(caseLevel, caseCharging, caseCached),
                isFlipped = false,
                isLidOpen = bleStatus?.isLidOpen ?: (aapSnapshot.caseBattery != null && !aapSnapshot.caseCached),
                rssi = bleStatus?.rssi ?: 0,
                bleAddress = connectedAddress ?: bleStatus?.bleAddress,
                timestampMs = maxOf(aapSnapshot.lastUpdatedMs, bleStatus?.timestampMs ?: 0L),
                rawHex = aapSnapshot.lastPacketHex ?: bleStatus?.rawHex.orEmpty(),
                batterySource = BatterySource.AAP_L2CAP
            )
        }

        return bleStatus?.copy(batterySource = BatterySource.BLE_BEACON)
    }
}
