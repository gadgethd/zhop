package io.github.hermesgadget.zhop.ui.components

import androidx.annotation.StringRes
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.DriverType

/** Everything the add/edit forms need to describe a driver without branching in each screen. */
data class DriverUiSpec(
    @StringRes val displayName: Int,
    @StringRes val cardSubtitle: Int,
    val defaultName: String,
    @StringRes val addressLabel: Int,
    val addressPlaceholder: String,
    @StringRes val credentialLabel: Int,
    val credentialRequired: Boolean,
    val serialField: Boolean,
    val discoverySupported: Boolean,
)

fun DriverType.uiSpec(): DriverUiSpec = when (this) {
    DriverType.MOONRAKER -> DriverUiSpec(
        displayName = R.string.components_driver_klipper_moonraker,
        cardSubtitle = R.string.components_driver_klipper_subtitle,
        defaultName = "Klipper printer",
        addressLabel = R.string.components_driver_moonraker_url,
        addressPlaceholder = "http://printer.local:7125",
        credentialLabel = R.string.components_driver_api_key_optional,
        credentialRequired = false,
        serialField = false,
        discoverySupported = false,
    )
    DriverType.BAMBUDDY -> DriverUiSpec(
        displayName = R.string.components_driver_bambuddy,
        cardSubtitle = R.string.components_driver_bambuddy_subtitle,
        defaultName = "Bambuddy printer",
        addressLabel = R.string.components_driver_bambuddy_url,
        addressPlaceholder = "http://bambuddy.local:8000",
        credentialLabel = R.string.components_driver_bambuddy_api_key_optional,
        credentialRequired = false,
        serialField = false,
        discoverySupported = true,
    )
    DriverType.BAMBU_LAN -> DriverUiSpec(
        displayName = R.string.components_driver_bambu_lan,
        cardSubtitle = R.string.components_driver_bambu_lan_subtitle,
        defaultName = "Bambu Lab printer",
        addressLabel = R.string.components_driver_printer_address,
        addressPlaceholder = "printer.local",
        credentialLabel = R.string.components_driver_lan_access_code,
        credentialRequired = true,
        serialField = true,
        discoverySupported = false,
    )
}

fun DriverType.defaultPrinterName(): String = uiSpec().defaultName
