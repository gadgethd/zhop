package io.github.hermesgadget.zhop.ui.settings

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Print
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.hermesgadget.zhop.R

enum class SettingsSection(@StringRes val titleRes: Int, val icon: ImageVector) {
    APPEARANCE(R.string.settings_appearance, Icons.Outlined.Palette),
    MONITORING(R.string.settings_monitoring, Icons.Outlined.Notifications),
    PRINTERS(R.string.settings_printers, Icons.Outlined.Print),
    GROUPS(R.string.settings_printer_groups, Icons.Outlined.Group),
    BACKUP(R.string.settings_backup, Icons.Outlined.Backup),
    NOTIFICATIONS(R.string.settings_section_notifications, Icons.Outlined.NotificationsActive),
    ABOUT(R.string.settings_about, Icons.Outlined.Info),
}
