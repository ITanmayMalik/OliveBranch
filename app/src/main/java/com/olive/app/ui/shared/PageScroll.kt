// Opening a page starts at its top, while its filters, tabs and typed text are still remembered.
package com.olive.app.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.unit.dp

/** Room a setup or PIN page leaves under its last item. Larger while Quick Exit floats at the bottom. */
internal val LocalSetupBottomClearance = compositionLocalOf { 40.dp }

/** ScrollState saves a single Int; lazy lists and grids save the first item and its offset. */
private fun isScrollPosition(value: Any) =
    value is Int || (value is List<*> && value.size == 2 && value.all { it is Int })

/**
 * Drops saved scroll positions when [content] is opened again. Put it inside a SaveableStateProvider,
 * around the page. Every other saved value is restored as before.
 */
@Composable
internal fun StartAtTop(content: @Composable () -> Unit) {
    val registry = LocalSaveableStateRegistry.current ?: return content()
    val fresh = remember(registry) {
        object : SaveableStateRegistry by registry {
            override fun consumeRestored(key: String): Any? =
                registry.consumeRestored(key)?.takeUnless(::isScrollPosition)
        }
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides fresh, content = content)
}
