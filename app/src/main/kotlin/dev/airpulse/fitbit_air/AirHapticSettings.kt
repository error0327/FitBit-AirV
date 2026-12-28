package dev.airpulse.fitbit_air

/**
 * `/settings` haptics bodies. Each entry is `Setting { haptics { intensity } }`;
 * intensities are 2 (low) and 3 (high).
 *
 * The Air pulses when the strength becomes different from the last non-off
 * strength. When a second change arrives before the first pulse plays, only
 * the second pulse is felt. [tap] therefore sends [alternate, target] in one
 * message for one pulse that leaves the tracker at the requested strength.
 */
internal object AirHapticSettings {
    private const val LOW = 2
    const val HIGH = 3

    fun write(intensity: Int): ByteArray = entries(intensity)

    fun tap(target: Int): ByteArray = entries(alternate(target), target)

    fun singleTap(original: Int, target: Int): ByteArray =
        if (target == original) tap(target) else write(target)

    fun alternate(intensity: Int): Int {
        require(intensity == LOW || intensity == HIGH) { "Unsupported haptic intensity." }
        return if (intensity == LOW) HIGH else LOW
    }

    private fun entries(vararg intensities: Int): ByteArray = intensities.flatMap { value ->
        require(value == LOW || value == HIGH) { "Unsupported haptic intensity." }
        listOf<Byte>(10, 4, 10, 2, 8, value.toByte())
    }.toByteArray()
}
