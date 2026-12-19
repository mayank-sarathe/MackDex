package io.github.mackdex.utils

import android.os.Build

/**
 * Which kind of device this is. MackDex is built for stock Android behaviour; a few spots
 * add handling for Xiaomi's HyperOS/MIUI on top (the primary test device), and only run it
 * there, so Pixel, Motorola, Nothing, OnePlus, Samsung and custom ROMs take the standard path.
 */
object DeviceProfile {
    private val maker = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()

    /** Xiaomi, Redmi and POCO devices (MIUI and HyperOS). */
    val isXiaomi: Boolean = listOf("xiaomi", "redmi", "poco").any { maker.contains(it) }

    /** A readable maker name for messages, such as "Samsung" or "Pixel". */
    val makerName: String = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
}
