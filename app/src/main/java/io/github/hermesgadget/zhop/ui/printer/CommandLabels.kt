package io.github.hermesgadget.zhop.ui.printer

import android.content.res.Resources
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.PrinterCommand

fun PrinterCommand.consoleLabel(resources: Resources): String = when (this) {
    PrinterCommand.Pause -> resources.getString(R.string.common_pause)
    PrinterCommand.Resume -> resources.getString(R.string.common_resume)
    PrinterCommand.Cancel -> resources.getString(R.string.common_cancel)
    PrinterCommand.Home -> resources.getString(R.string.printer_cmd_home)
    PrinterCommand.MotorsOff -> resources.getString(R.string.printer_cmd_motors_off)
    PrinterCommand.EmergencyStop -> resources.getString(R.string.printer_cmd_emergency_stop)
    is PrinterCommand.SetNozzleTarget -> resources.getString(R.string.printer_cmd_set_nozzle, celsius)
    is PrinterCommand.SetBedTarget -> resources.getString(R.string.printer_cmd_set_bed, celsius)
    is PrinterCommand.SetFanPercent -> resources.getString(R.string.printer_cmd_set_fan, percent)
    is PrinterCommand.SetSpeedPercent -> resources.getString(R.string.printer_cmd_set_speed, percent)
    is PrinterCommand.Jog -> resources.getString(R.string.printer_cmd_jog, axis, millimeters.toString())
    is PrinterCommand.Extrude -> resources.getString(R.string.printer_cmd_extrude, millimeters.toString())
    is PrinterCommand.RunMacro -> resources.getString(R.string.printer_cmd_run_macro, name)
    is PrinterCommand.RunGcode -> script.lineSequence().firstOrNull()?.take(80) ?: resources.getString(R.string.printer_cmd_run_gcode)
    is PrinterCommand.SetLight -> resources.getString(if (on) R.string.printer_light_on else R.string.printer_light_off)
    is PrinterCommand.SetPin -> resources.getString(R.string.printer_cmd_set_pin, id)
    is PrinterCommand.LoadAmsTray -> resources.getString(R.string.printer_cmd_load_tray, trayId)
    is PrinterCommand.StartFile -> resources.getString(R.string.printer_cmd_start_file, file.name)
}
