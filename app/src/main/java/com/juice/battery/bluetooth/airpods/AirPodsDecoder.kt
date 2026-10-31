package com.juice.battery.bluetooth.airpods

/** One decoded Proximity Pairing advertisement. Levels are 0–100 in 10% steps, or null when unknown. */
data class AirPodsBroadcast(
    val modelId: Int,
    val model: AirPodsModel,
    val leftLevel: Int?,
    val rightLevel: Int?,
    val caseLevel: Int?,
    val leftCharging: Boolean,
    val rightCharging: Boolean,
    val caseCharging: Boolean,
    val leftInEar: Boolean,
    val rightInEar: Boolean,
    /** True when the case lid is open, false when closed, null when the message doesn't say. */
    val lidOpen: Boolean?,
    /** Which pod sent the advertisement ("primary"). Used to un-swap left and right. */
    val primaryIsLeft: Boolean,
    val rssi: Int,
    val timestamp: Long
)

/**
 * Decodes Apple's "Proximity Pairing" message (type 0x07) from manufacturer-specific data
 * with company ID 0x004C.
 *
 * Android hands us the manufacturer data *without* the 2-byte company ID, so the layout is:
 *
 * ```
 * [0]  0x07  message type (Proximity Pairing)
 * [1]  0x19  length of the rest of the message (25)
 * [2]        prefix / pairing state
 * [3..4]     model ID (big-endian, e.g. 0x1420 = AirPods Pro 2)
 * [5]        status: bit5 = the broadcasting ("primary") pod is the LEFT one,
 *                    bit1 = primary pod in ear, bit3 = secondary pod in ear
 * [6]        pod batteries: low nibble = primary pod, high nibble = secondary pod
 * [7]        high nibble = charging flags (bit0 primary, bit1 secondary, bit2 case),
 *            low nibble  = case battery
 * [8]        lid byte: bit3 set = lid closed
 * [9]        colour
 * ...        encrypted payload
 * ```
 *
 * Battery nibbles are 0–10 (×10%), 15 means "unknown". Values 11–14 are also treated as unknown.
 * Because the low nibble always belongs to whichever pod is broadcasting, the bit-5 flag is what
 * keeps left and right from being swapped.
 */
object AirPodsDecoder {

    const val APPLE_COMPANY_ID = 0x004C
    const val PROXIMITY_PAIRING_TYPE = 0x07

    fun decode(manufacturerData: ByteArray, rssi: Int, timestamp: Long): AirPodsBroadcast? {
        val payload = findProximityPayload(manufacturerData) ?: return null
        // We need at least up to the charging/case byte.
        if (payload.size < 6) return null

        val modelId = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
        val status = payload[3].toInt() and 0xFF
        val pods = payload[4].toInt() and 0xFF
        val chargeAndCase = payload[5].toInt() and 0xFF
        val lidByte = if (payload.size > 6) payload[6].toInt() and 0xFF else null

        val primaryIsLeft = (status and 0x20) != 0

        val primaryLevel = nibbleToPercent(pods and 0x0F)
        val secondaryLevel = nibbleToPercent((pods shr 4) and 0x0F)

        val chargeFlags = (chargeAndCase shr 4) and 0x0F
        val primaryCharging = (chargeFlags and 0x01) != 0
        val secondaryCharging = (chargeFlags and 0x02) != 0
        val caseCharging = (chargeFlags and 0x04) != 0
        val caseLevel = nibbleToPercent(chargeAndCase and 0x0F)

        val primaryInEar = (status and 0x02) != 0
        val secondaryInEar = (status and 0x08) != 0

        val model = AirPodsModel.fromId(modelId)

        val left: Int?
        val right: Int?
        val leftCharging: Boolean
        val rightCharging: Boolean
        val leftInEar: Boolean
        val rightInEar: Boolean
        if (primaryIsLeft) {
            left = primaryLevel; right = secondaryLevel
            leftCharging = primaryCharging; rightCharging = secondaryCharging
            leftInEar = primaryInEar; rightInEar = secondaryInEar
        } else {
            left = secondaryLevel; right = primaryLevel
            leftCharging = secondaryCharging; rightCharging = primaryCharging
            leftInEar = secondaryInEar; rightInEar = primaryInEar
        }

        return if (model.single) {
            // Over-ear headphones: the broadcasting unit's nibble is the headphone battery.
            AirPodsBroadcast(
                modelId = modelId,
                model = model,
                leftLevel = primaryLevel,
                rightLevel = null,
                caseLevel = null,
                leftCharging = primaryCharging,
                rightCharging = false,
                caseCharging = false,
                leftInEar = primaryInEar,
                rightInEar = false,
                lidOpen = null,
                primaryIsLeft = true,
                rssi = rssi,
                timestamp = timestamp
            )
        } else {
            AirPodsBroadcast(
                modelId = modelId,
                model = model,
                leftLevel = left,
                rightLevel = right,
                caseLevel = caseLevel,
                leftCharging = leftCharging,
                rightCharging = rightCharging,
                caseCharging = caseCharging,
                leftInEar = leftInEar,
                rightInEar = rightInEar,
                lidOpen = lidByte?.let { (it and 0x08) == 0 },
                primaryIsLeft = primaryIsLeft,
                rssi = rssi,
                timestamp = timestamp
            )
        }
    }

    /** 0–10 → 0–100 %, anything else (incl. 15 = unknown) → null. */
    fun nibbleToPercent(nibble: Int): Int? = if (nibble in 0..10) nibble * 10 else null

    /**
     * Apple manufacturer data can carry several type/length/value messages back to back.
     * Returns the bytes *after* the type and length of the Proximity Pairing message.
     */
    fun findProximityPayload(data: ByteArray): ByteArray? {
        var i = 0
        while (i + 1 < data.size) {
            val type = data[i].toInt() and 0xFF
            val length = data[i + 1].toInt() and 0xFF
            val start = i + 2
            val end = minOf(start + length, data.size)
            if (type == PROXIMITY_PAIRING_TYPE) {
                return if (end > start) data.copyOfRange(start, end) else null
            }
            if (length == 0) return null
            i = start + length
        }
        return null
    }
}
