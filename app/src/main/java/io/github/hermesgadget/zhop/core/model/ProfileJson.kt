package io.github.hermesgadget.zhop.core.model

import kotlinx.serialization.json.Json

val ZhopJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
    explicitNulls = false
    prettyPrint = true
}
