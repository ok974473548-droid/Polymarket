package com.kontur.market

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras

/**
 * 3.17: a screen's [ViewModel] — its logic and network work apart from the drawing, tested without a screen. The app has
 * one activity and no navigation library, so a model belongs to the place that shows it: it is created with it and
 * cleared (its work stopped) when that place leaves, instead of living in the activity for the whole session.
 */
@Composable
internal inline fun <reified T : ViewModel> screenModel(vararg keys: Any?, crossinline create: () -> T): T {
    val store = remember(*keys) { ViewModelStore() }
    DisposableEffect(store) { onDispose { store.clear() } }
    return remember(store) {
        ViewModelProvider.create(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: kotlin.reflect.KClass<V>, extras: CreationExtras): V = create() as V
        })[T::class]
    }
}
