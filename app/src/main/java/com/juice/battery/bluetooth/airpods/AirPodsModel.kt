package com.juice.battery.bluetooth.airpods

/**
 * Apple audio models, identified by the 16-bit model ID in the Proximity Pairing message
 * (bytes 3–4 of Apple's manufacturer data, big-endian).
 *
 * IDs for the newest models are best-effort; "Any model" in Settings always works.
 */
enum class AirPodsModel(
    val displayName: String,
    val ids: Set<Int>,
    /** Over-ear / single-unit headphones report one battery instead of left + right. */
    val single: Boolean = false,
    val selectable: Boolean = true
) {
    AIRPODS_1("AirPods (1st gen)", setOf(0x0220)),
    AIRPODS_2("AirPods (2nd gen)", setOf(0x0F20)),
    AIRPODS_3("AirPods (3rd gen)", setOf(0x1320)),
    AIRPODS_4("AirPods 4", setOf(0x1920, 0x1B20)),
    AIRPODS_PRO("AirPods Pro", setOf(0x0E20)),
    AIRPODS_PRO_2("AirPods Pro 2", setOf(0x1420, 0x2420)),
    AIRPODS_PRO_3("AirPods Pro 3", setOf(0x2720)),
    AIRPODS_MAX("AirPods Max", setOf(0x0A20, 0x1F20), single = true),
    POWERBEATS_PRO("Powerbeats Pro", setOf(0x0B20, 0x1D20)),
    BEATS_FIT_PRO("Beats Fit Pro", setOf(0x1220)),
    BEATS_STUDIO_BUDS("Beats Studio Buds", setOf(0x1120, 0x1620)),
    BEATS_SOLO_STUDIO("Beats Solo / Studio", setOf(0x0620, 0x0920, 0x0C20, 0x1720, 0x2520), single = true),
    BEATS_OTHER("Beats", setOf(0x0320, 0x0520, 0x1020)),
    UNKNOWN("AirPods", emptySet(), selectable = false);

    /** Earbuds have a charging case; over-ear models don't. */
    val hasCase: Boolean get() = !single

    companion object {
        /** Settings value meaning "accept any Apple/Beats model". */
        const val KEY_ANY = "ANY"

        /** Settings value meaning "I don't have AirPods — don't scan". */
        const val KEY_NONE = "NONE"

        fun fromId(id: Int): AirPodsModel = entries.firstOrNull { id in it.ids } ?: UNKNOWN

        fun fromKey(key: String?): AirPodsModel? = entries.firstOrNull { it.name == key }

        fun selectable(): List<AirPodsModel> = entries.filter { it.selectable }

        fun describeKey(key: String): String = when (key) {
            KEY_ANY -> "Any model"
            KEY_NONE -> "I don't have AirPods"
            else -> fromKey(key)?.displayName ?: "Any model"
        }
    }
}
