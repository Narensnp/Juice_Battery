package com.juice.battery.data

import com.juice.battery.bluetooth.BtDeviceInfo
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.db.ChargeEventEntity
import com.juice.battery.data.db.DeviceEntity
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.DeviceType
import com.juice.battery.data.model.PhoneBattery
import com.juice.battery.data.model.ReminderMode
import com.juice.battery.data.model.SourceReading
import com.juice.battery.data.settings.JuiceSettings

data class MergeInputs(
    val now: Long,
    val phone: PhoneBattery?,
    val connected: Map<String, BtDeviceInfo>,
    val system: Map<String, SourceReading>,
    val gatt: Map<String, SourceReading>,
    val airPods: AirPodsState?,
    val entities: List<DeviceEntity>,
    val chargeEvents: List<ChargeEventEntity>,
    val settings: JuiceSettings,
    val diagnostics: Map<String, DeviceDiagnostics>
)

/**
 * Merges every source into one list of devices, de-duplicated by Bluetooth address and
 * preferring the most reliable source (Official > System > AirPods broadcast).
 */
object DeviceMerger {

    const val PHONE_KEY = "phone"
    const val VIRTUAL_AIRPODS_KEY = "airpods"
    const val PHONE_NAME = "This phone"
    private const val AIRPODS_FRESH_MS = 15 * 60_000L

    fun merge(i: MergeInputs): List<UnifiedDevice> {
        val now = i.now
        val entities = i.entities.associateBy { it.address }
        val eventsByAddress = i.chargeEvents.groupBy { it.address }
        val result = ArrayList<UnifiedDevice>()

        // 1) This phone — always first.
        val phoneEntity = entities[PHONE_KEY]
        val phoneLevel = i.phone?.level ?: phoneEntity?.lastLevel
        result += UnifiedDevice(
            key = PHONE_KEY,
            name = phoneEntity?.customName?.takeIf { it.isNotBlank() } ?: PHONE_NAME,
            originalName = PHONE_NAME,
            type = DeviceType.PHONE,
            connected = true,
            level = phoneLevel,
            charging = i.phone?.charging ?: (phoneEntity?.lastCharging ?: false),
            source = BatterySource.PHONE,
            updatedAt = i.phone?.timestamp ?: phoneEntity?.lastReadingAt,
            lastSeen = now,
            status = if (phoneLevel != null) DeviceStatus.LIVE else DeviceStatus.CHECKING,
            temperatureC = i.phone?.temperatureC,
            plugType = i.phone?.plugType,
            isPhone = true,
            alertThreshold = phoneEntity?.alertThreshold ?: i.settings.defaultLowThreshold,
            customThreshold = phoneEntity?.alertThreshold != null
        )

        // 2) Where do AirPods broadcasts belong?
        val airPods = i.airPods?.takeIf { i.settings.airPodsModel != AirPodsModel.KEY_NONE }
        val airPodsFresh = airPods?.isFresh(now, AIRPODS_FRESH_MS) == true
        val connectedApple = i.connected.values.firstOrNull { it.isAppleAudio }
        val airPodsTargetKey: String? = when {
            airPods == null -> null
            connectedApple != null -> connectedApple.address
            else -> i.entities.filter { it.isAppleAudio }.maxByOrNull { it.lastSeen }?.address
                ?: if (airPodsFresh) VIRTUAL_AIRPODS_KEY else null
        }

        // 3) Connected devices.
        for (info in i.connected.values) {
            val entity = entities[info.address]
            val attempts = i.diagnostics[info.address]?.attempts ?: emptyMap()
            val attachAirPods = info.address == airPodsTargetKey
            val ap = if (attachAirPods) airPods else null
            val apUsable = ap?.takeIf { it.overallLevel != null && it.isFresh(now, AIRPODS_FRESH_MS * 4) }

            val best = listOfNotNull(i.gatt[info.address], i.system[info.address]).maxByOrNull { it.source.rank }
            val level = best?.level ?: apUsable?.overallLevel
            val source = best?.source ?: if (apUsable != null) BatterySource.AIRPODS else null
            val charging = best?.charging ?: (apUsable?.anyPodCharging ?: false)
            val updatedAt = best?.timestamp ?: apUsable?.lastBroadcastAt

            val noSourceWorks = noSourceWorks(attempts)
            val checking = attempts.isEmpty() || attempts.values.any { it.result == AttemptResult.PENDING }
            val mode = ReminderMode.fromCode(entity?.reminderMode ?: 0)
            val events = eventsByAddress[info.address].orEmpty()
            val reminderOn = reminderActive(
                mode = mode,
                isFit3 = info.isFit3,
                noSourceWorks = noSourceWorks,
                hasEvents = events.isNotEmpty(),
                hasLevel = level != null,
                enabled = i.settings.remindersEnabled
            )
            val status = when {
                level != null -> DeviceStatus.LIVE
                reminderOn -> DeviceStatus.REMINDER
                checking && !noSourceWorks -> DeviceStatus.CHECKING
                else -> DeviceStatus.NO_BATTERY_SHARED
            }
            result += UnifiedDevice(
                key = info.address,
                name = entity?.customName?.takeIf { it.isNotBlank() } ?: info.name,
                originalName = info.name,
                type = info.type,
                connected = true,
                level = level,
                charging = charging,
                source = source,
                updatedAt = updatedAt,
                lastSeen = now,
                status = status,
                airPods = ap,
                airPodsNearby = airPodsFresh && ap != null,
                reminder = if (reminderOn) ReminderCalculator.reminderInfo(events, i.settings.defaultChargeDays, now) else null,
                reminderMode = mode,
                isFit3 = info.isFit3,
                alertThreshold = entity?.alertThreshold ?: i.settings.defaultLowThreshold,
                customThreshold = entity?.alertThreshold != null,
                hidden = entity?.hidden ?: false,
                noSourceWorks = noSourceWorks
            )
        }

        // 4) Known devices that aren't connected right now.
        for (entity in i.entities) {
            if (entity.address == PHONE_KEY || entity.address in i.connected) continue
            val attachAirPods = entity.address == airPodsTargetKey
            val ap = if (attachAirPods) airPods else null
            val apLive = ap != null && airPodsFresh && ap.overallLevel != null
            val mode = ReminderMode.fromCode(entity.reminderMode)
            val events = eventsByAddress[entity.address].orEmpty()
            val reminderOn = reminderActive(
                mode = mode,
                isFit3 = entity.isFit3,
                noSourceWorks = entity.lastLevel == null,
                hasEvents = events.isNotEmpty(),
                hasLevel = apLive,
                enabled = i.settings.remindersEnabled
            )
            // Don't clutter the dashboard with devices that never reported anything.
            if (entity.lastLevel == null && !reminderOn && ap == null) continue

            val level = if (apLive) ap?.overallLevel else entity.lastLevel
            val status = when {
                apLive -> DeviceStatus.LIVE
                reminderOn && (entity.lastLevel == null || mode == ReminderMode.ON) -> DeviceStatus.REMINDER
                else -> DeviceStatus.DISCONNECTED
            }
            result += UnifiedDevice(
                key = entity.address,
                name = entity.customName?.takeIf { it.isNotBlank() } ?: entity.name,
                originalName = entity.name,
                type = DeviceType.fromName(entity.type),
                connected = false,
                level = level,
                charging = if (apLive) (ap?.anyPodCharging ?: false) else entity.lastCharging,
                source = if (apLive) BatterySource.AIRPODS else BatterySource.fromName(entity.lastSource),
                updatedAt = if (apLive) ap?.lastBroadcastAt else entity.lastReadingAt,
                lastSeen = if (apLive) ap?.lastBroadcastAt else entity.lastSeen,
                status = status,
                airPods = ap,
                airPodsNearby = apLive,
                reminder = if (reminderOn) ReminderCalculator.reminderInfo(events, i.settings.defaultChargeDays, now) else null,
                reminderMode = mode,
                isFit3 = entity.isFit3,
                alertThreshold = entity.alertThreshold ?: i.settings.defaultLowThreshold,
                customThreshold = entity.alertThreshold != null,
                hidden = entity.hidden
            )
        }

        // 5) AirPods heard nearby but never connected to this phone.
        if (airPodsTargetKey == VIRTUAL_AIRPODS_KEY && airPods != null) {
            result += UnifiedDevice(
                key = VIRTUAL_AIRPODS_KEY,
                name = airPods.displayName,
                originalName = airPods.displayName,
                type = DeviceType.EARBUDS,
                connected = false,
                level = airPods.overallLevel,
                charging = airPods.anyPodCharging,
                source = BatterySource.AIRPODS,
                updatedAt = airPods.lastBroadcastAt,
                lastSeen = airPods.lastBroadcastAt,
                status = if (airPods.overallLevel != null) DeviceStatus.LIVE else DeviceStatus.CHECKING,
                airPods = airPods,
                airPodsNearby = true,
                alertThreshold = i.settings.defaultLowThreshold
            )
        }

        return result.sortedWith(
            compareBy<UnifiedDevice> { sortGroup(it) }
                .thenBy { if (it.connected) it.name.lowercase() else "" }
                .thenByDescending { it.lastSeen ?: 0L }
        )
    }

    private fun sortGroup(d: UnifiedDevice): Int = when {
        d.isPhone -> 0
        d.connected -> 1
        d.airPodsNearby -> 2
        d.status == DeviceStatus.REMINDER -> 3
        else -> 4
    }

    fun noSourceWorks(attempts: Map<BatterySource, SourceAttempt>): Boolean {
        val official = attempts[BatterySource.OFFICIAL]?.result
        val system = attempts[BatterySource.SYSTEM]?.result
        return official != null && system != null && official.isNegative && system.isNegative
    }

    private fun reminderActive(
        mode: ReminderMode,
        isFit3: Boolean,
        noSourceWorks: Boolean,
        hasEvents: Boolean,
        hasLevel: Boolean,
        enabled: Boolean
    ): Boolean {
        if (!enabled) return false
        return when (mode) {
            ReminderMode.ON -> true
            ReminderMode.OFF -> false
            ReminderMode.AUTO -> !hasLevel && isFit3 && (noSourceWorks || hasEvents)
        }
    }

    fun toWidgetItems(devices: List<UnifiedDevice>): List<WidgetItem> = devices
        .filter { !it.hidden }
        .map { d ->
            val ap = d.airPods
            val reminder = d.reminder
            when {
                ap != null && (ap.left.level != null || ap.right.level != null || ap.case.level != null) -> WidgetItem(
                    name = d.name,
                    kind = WidgetItem.Kind.AIRPODS,
                    level = d.level,
                    charging = d.charging,
                    left = ap.left.level,
                    right = if (ap.single) null else ap.right.level,
                    case = if (ap.single) null else ap.case.level,
                    connected = d.connected || d.airPodsNearby
                )
                d.status == DeviceStatus.REMINDER && reminder != null -> WidgetItem(
                    name = d.name,
                    kind = WidgetItem.Kind.REMINDER,
                    level = null,
                    charging = false,
                    daysSinceCharge = reminder.daysSinceCharge?.toInt(),
                    connected = d.connected
                )
                d.level != null -> WidgetItem(
                    name = d.name,
                    kind = WidgetItem.Kind.LEVEL,
                    level = d.level,
                    charging = d.charging,
                    connected = d.connected
                )
                else -> WidgetItem(
                    name = d.name,
                    kind = WidgetItem.Kind.UNKNOWN,
                    level = null,
                    charging = false,
                    connected = d.connected
                )
            }
        }
}
