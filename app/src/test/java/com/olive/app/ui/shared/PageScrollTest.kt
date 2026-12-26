package com.olive.app.ui.shared

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PageScrollTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun reopeningAPageStartsAtItsTopAndKeepsItsOtherState() {
        var page by mutableStateOf("list")
        lateinit var scroll: LazyListState
        var filter = ""
        var setFilter: (String) -> Unit = {}
        compose.setContent {
            val saved = rememberSaveableStateHolder()
            saved.SaveableStateProvider(page) {
                StartAtTop {
                    if (page == "list") {
                        scroll = rememberLazyListState()
                        var chosen by rememberSaveable { mutableStateOf("all") }
                        filter = chosen
                        setFilter = { chosen = it }
                        LazyColumn(state = scroll) { items(200) { Text("Row $it") } }
                    } else Text("Other")
                }
            }
        }
        compose.runOnIdle { setFilter("open"); scroll.requestScrollToItem(80) }
        compose.runOnIdle { assertEquals(80, scroll.firstVisibleItemIndex) }
        compose.runOnIdle { page = "other" }
        compose.runOnIdle { page = "list" }
        compose.runOnIdle {
            assertEquals(0, scroll.firstVisibleItemIndex)
            assertEquals("open", filter)
        }
    }
}
