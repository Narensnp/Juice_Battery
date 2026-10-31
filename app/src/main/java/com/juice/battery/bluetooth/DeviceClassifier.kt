package com.juice.battery.bluetooth

import com.juice.battery.data.model.DeviceType

/** Picks a device-type icon from the device name first, then the Bluetooth Class of Device. */
object DeviceClassifier {

    // Major device classes (Bluetooth Assigned Numbers, bits 8–12 of the CoD).
    private const val MAJOR_COMPUTER = 0x0100
    private const val MAJOR_PHONE = 0x0200
    private const val MAJOR_AUDIO_VIDEO = 0x0400
    private const val MAJOR_PERIPHERAL = 0x0500
    private const val MAJOR_WEARABLE = 0x0700
    private const val MAJOR_TOY = 0x0800
    private const val MAJOR_HEALTH = 0x0900

    private val earbudWords = listOf(
        "airpods", "buds", "earbud", "beats", "pods", "headphone", "headset", "earphone",
        "wf-", "wh-", "jabra", "bose qc", "soundcore", "pixel buds", "galaxy buds", "nothing ear", "freebuds"
    )
    private val bandWords = listOf("galaxy fit", "fit3", "fit2", "band", "watch", "gear", "garmin", "fitbit", "amazfit", "whoop")
    private val keyboardWords = listOf("keyboard", "keys", "k380", "k780", "magic keyboard")
    private val mouseWords = listOf("mouse", "mx master", "mx anywhere", "trackball", "trackpad")
    private val controllerWords = listOf("controller", "xbox", "dualsense", "dualshock", "gamepad", "joy-con", "8bitdo", "pro controller")
    private val speakerWords = listOf("speaker", "jbl", "soundlink", "boom", "sonos", "megaboom", "soundbar")

    fun classify(name: String?, majorClass: Int?, deviceClass: Int?): DeviceType {
        val n = name?.lowercase().orEmpty()
        if (n.isNotEmpty()) {
            when {
                controllerWords.any { n.contains(it) } -> return DeviceType.CONTROLLER
                keyboardWords.any { n.contains(it) } -> return DeviceType.KEYBOARD
                mouseWords.any { n.contains(it) } -> return DeviceType.MOUSE
                bandWords.any { n.contains(it) } -> return DeviceType.BAND
                earbudWords.any { n.contains(it) } -> return DeviceType.EARBUDS
                speakerWords.any { n.contains(it) } -> return DeviceType.SPEAKER
            }
        }
        val major = majorClass ?: return DeviceType.GENERIC
        val minor = deviceClass ?: 0
        return when (major) {
            MAJOR_PHONE -> DeviceType.PHONE
            MAJOR_WEARABLE, MAJOR_HEALTH -> DeviceType.BAND
            MAJOR_TOY -> DeviceType.CONTROLLER
            MAJOR_AUDIO_VIDEO -> when (minor) {
                // Loudspeaker, portable audio, HiFi, car audio
                0x0414, 0x041C, 0x0428, 0x0420 -> DeviceType.SPEAKER
                else -> DeviceType.EARBUDS
            }
            MAJOR_PERIPHERAL -> {
                val keyboard = (minor and 0x40) != 0
                val pointing = (minor and 0x80) != 0
                val subtype = minor and 0x3C
                when {
                    keyboard -> DeviceType.KEYBOARD
                    pointing -> DeviceType.MOUSE
                    subtype == 0x04 || subtype == 0x08 -> DeviceType.CONTROLLER // joystick / gamepad
                    else -> DeviceType.GENERIC
                }
            }
            MAJOR_COMPUTER -> DeviceType.GENERIC
            else -> DeviceType.GENERIC
        }
    }

    fun isAppleAudio(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.contains("airpods") || n.contains("beats") || n.contains("powerbeats")
    }

    fun isGalaxyFit3(name: String?): Boolean {
        val n = name?.lowercase() ?: return false
        return n.contains("galaxy fit3") || n.contains("galaxy fit 3") || n.contains("fit3")
    }
}
