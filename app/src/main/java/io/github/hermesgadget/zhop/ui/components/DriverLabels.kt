package io.github.hermesgadget.zhop.ui.components

import io.github.hermesgadget.zhop.core.model.DriverType

/** Everything the add/edit forms need to describe a driver without branching in each screen. */
data class DriverUiSpec(
    val displayName: String,
    val cardSubtitle: String,
    val defaultName: String,
    val addressLabel: String,
    val addressPlaceholder: String,
    val credentialLabel: String,
    val credentialRequired: Boolean,
    val serialField: Boolean,
    val discoverySupported: Boolean,
)

fun DriverType.uiSpec(): DriverUiSpec = when (this) {
    DriverType.MOONRAKER -> DriverUiSpec(
        displayName = "Klipper / Moonraker",
        cardSubtitle = "Klipper · Moonraker",
        defaultName = "Klipper printer",
        addressLabel = "Moonraker URL",
        addressPlaceholder = "http://printer.local:7125",
        credentialLabel = "API key (optional)",
        credentialRequired = false,
        serialField = false,
        discoverySupported = false,
    )
    DriverType.BAMBUDDY -> DriverUiSpec(
        displayName = "Bambu / Bambuddy",
        cardSubtitle = "Bambu Lab · Bambuddy",
        defaultName = "Bambuddy printer",
        addressLabel = "Bambuddy URL",
        addressPlaceholder = "http://bambuddy.local:8000",
        credentialLabel = "Bambuddy API key (optional)",
        credentialRequired = false,
        serialField = false,
        discoverySupported = true,
    )
    DriverType.BAMBU_LAN -> DriverUiSpec(
        displayName = "Bambu Lab (LAN)",
        cardSubtitle = "Bambu Lab · LAN",
        defaultName = "Bambu Lab printer",
        addressLabel = "Printer address",
        addressPlaceholder = "printer.local",
        credentialLabel = "LAN access code",
        credentialRequired = true,
        serialField = true,
        discoverySupported = false,
    )
}

fun DriverType.displayName(): String = uiSpec().displayName
fun DriverType.cardSubtitle(): String = uiSpec().cardSubtitle
fun DriverType.addressLabel(): String = uiSpec().addressLabel
fun DriverType.defaultPrinterName(): String = uiSpec().defaultName
