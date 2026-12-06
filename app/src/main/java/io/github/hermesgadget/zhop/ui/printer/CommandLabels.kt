package io.github.hermesgadget.zhop.ui.printer

import io.github.hermesgadget.zhop.core.model.PrinterCommand

fun PrinterCommand.consoleLabel(): String = when (this) {
    PrinterCommand.Pause -> "Pause"
    PrinterCommand.Resume -> "Resume"
    PrinterCommand.Cancel -> "Cancel"
    PrinterCommand.Home -> "Home"
    PrinterCommand.EmergencyStop -> "Emergency stop"
    is PrinterCommand.SetNozzleTarget -> "Nozzle ${celsius}°C"
    is PrinterCommand.SetBedTarget -> "Bed ${celsius}°C"
    is PrinterCommand.SetFanPercent -> "Fan $percent%"
    is PrinterCommand.SetSpeedPercent -> "Speed $percent%"
    is PrinterCommand.Jog -> "Jog $axis ${millimeters}mm"
    is PrinterCommand.Extrude -> "Extrude ${millimeters}mm"
    is PrinterCommand.RunMacro -> "Macro $name"
    is PrinterCommand.RunGcode -> script.lineSequence().firstOrNull()?.take(80) ?: "G-code"
    is PrinterCommand.SetLight -> if (on) "Light on" else "Light off"
    is PrinterCommand.SetPin -> "Set $id"
    is PrinterCommand.LoadAmsTray -> "Load tray $trayId"
    is PrinterCommand.StartFile -> "Start ${file.name}"
}
