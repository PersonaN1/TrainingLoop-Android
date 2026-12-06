package io.github.personan1.trainingloop.data

import android.content.Context
import android.content.res.Configuration
import io.github.personan1.trainingloop.R
import io.github.personan1.trainingloop.core.CoreLanguage

/**
 * The language of the app's own strings, as Android resolved them (iOS `Bundle.main.preferredLocalizations.first`):
 * the best match among the app's localizations across the user's whole language list, not the first device
 * locale. With [Українська, Русский] the interface is Russian, so the example names are Russian too.
 */
fun Context.contentLanguage(): CoreLanguage = CoreLanguage.fromCode(getString(R.string.content_language))

/** [contentLanguage] for a configuration the system just sent (a language change while the process lives). */
fun Context.contentLanguage(configuration: Configuration): CoreLanguage =
    createConfigurationContext(configuration).contentLanguage()
