package io.github.personan1.trainingloop.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.personan1.trainingloop.R

/**
 * "Language: English": the language the app runs in, named in itself. Opens the system page with this app's language
 * (SPEC D28). Only Android 13+ has a per-app language; on older versions the app follows the system and the row is absent.
 */
@Composable
fun LanguageRow() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    LinkRow(
        title = stringResource(R.string.settings_language),
        value = stringResource(R.string.settings_language_name),
        onClick = { openAppLanguageSettings(context) },
    )
}

/** Whether [LanguageRow] shows anything, so callers can skip the divider before it. */
val hasLanguageRow: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun openAppLanguageSettings(context: Context) {
    val app = Uri.fromParts("package", context.packageName, null)
    try {
        context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, app))
    } catch (_: ActivityNotFoundException) {
        // Some vendor builds drop the page; the app's info screen links to it there.
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }
}
