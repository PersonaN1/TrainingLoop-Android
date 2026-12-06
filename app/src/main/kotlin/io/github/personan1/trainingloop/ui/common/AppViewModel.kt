package io.github.personan1.trainingloop.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.personan1.trainingloop.data.AppContainer
import io.github.personan1.trainingloop.ui.LocalAppContainer

/**
 * A `ViewModel` of the current navigation entry, built from the app container (manual DI, no Hilt; as in
 * SetLoop-Android). Pass a [key] when one entry could host several instances (e.g. the route's id).
 *
 * ```
 * val viewModel = appViewModel(key = templateId) { TemplatePreviewViewModel(UUID.fromString(templateId), it.templates) }
 * ```
 * View models take repositories (not the container) so tests build them on a `TestDatabase`.
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = LocalAppContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}
