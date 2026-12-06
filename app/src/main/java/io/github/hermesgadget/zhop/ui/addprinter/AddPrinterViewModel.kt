package io.github.hermesgadget.zhop.ui.addprinter

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.core.data.FleetRepository
import io.github.hermesgadget.zhop.core.model.DriverType

class AddPrinterViewModel(repository: FleetRepository) : ViewModel() {
    private val pairing = PrinterPairing(
        viewModelScope,
        repository::probe,
        { profiles, key ->
            if (profiles.size == 1 && profiles.single().driver != DriverType.BAMBUDDY) {
                repository.saveProfile(profiles.single(), key)
            } else {
                repository.saveProfiles(profiles, key)
            }
        },
        repository::newProfileId,
        repository::nextSortOrder,
    )
    internal val state = pairing.state

    fun setDriver(value: DriverType) = pairing.setDriver(value)
    fun setName(value: String) = pairing.setName(value)
    fun setUrl(value: String) = pairing.setUrl(value)
    fun setSerial(value: String) = pairing.setSerial(value)
    fun setApiKey(value: String) = pairing.setApiKey(value)
    fun toggleSelected(id: String) = pairing.toggleSelected(id)
    fun test() = pairing.test()
    fun save() = pairing.save()
}
