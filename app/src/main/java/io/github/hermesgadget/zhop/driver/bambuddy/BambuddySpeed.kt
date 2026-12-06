package io.github.hermesgadget.zhop.driver.bambuddy

/**
 * Bambuddy exposes four print-speed modes. Keep the outward percentages and the
 * inbound mode numbers in one place so the mapper and command encoder cannot drift.
 */
internal object BambuddySpeed {
    private val levels = listOf(50, 100, 124, 166)

    fun modeFor(percent: Int): Int = when {
        percent <= 50 -> 1
        percent <= 100 -> 2
        percent <= 124 -> 3
        else -> 4
    }

    fun percentFor(mode: Int?): Int? = mode?.let { levels.getOrNull(it - 1) }
}
