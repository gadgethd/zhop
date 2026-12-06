package io.github.hermesgadget.zhop.driver.bambuddy

import io.github.hermesgadget.zhop.core.model.PrinterProfile
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

internal fun PrinterProfile.printerId(): Int? =
    driverOptions["printerId"]?.jsonPrimitive?.intOrNull
