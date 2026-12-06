package io.github.hermesgadget.zhop

import android.content.Context
import io.github.hermesgadget.zhop.core.data.FileGateway
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.data.ProfileStore
import io.github.hermesgadget.zhop.core.data.SecretStore
import io.github.hermesgadget.zhop.core.data.SettingsStore
import io.github.hermesgadget.zhop.driver.bambuddy.BambuddyDriver
import io.github.hermesgadget.zhop.driver.bambu.BambuLanDriver
import io.github.hermesgadget.zhop.driver.demo.DemoBambuDriver
import io.github.hermesgadget.zhop.driver.moonraker.MoonrakerDriver
import io.github.hermesgadget.zhop.widget.WidgetPublisher

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val profileStore = ProfileStore(appContext)
    val secretStore = SecretStore(appContext)
    val settingsStore = SettingsStore(appContext)
    val repository = FleetRepository(
        profileStore = profileStore,
        secretStore = secretStore,
        drivers = buildList {
            add(MoonrakerDriver())
            add(BambuddyDriver())
            if (BuildConfig.DEBUG) add(DemoBambuDriver(appContext)) else add(BambuLanDriver())
        },
    )
    val widgetPublisher = WidgetPublisher(appContext)
    val fileGateway = FileGateway(appContext)
}
