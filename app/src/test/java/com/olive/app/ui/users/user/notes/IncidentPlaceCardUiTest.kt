// Incident place card: suggestions, search and location failures, and the map pin toggle.
package com.olive.app.ui.users.user.notes

import androidx.compose.runtime.remember
import android.Manifest
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.R
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class IncidentPlaceCardUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private fun text(id: Int) = context.getString(id)

    private var suggestions by mutableStateOf(emptyList<AddressSuggestion>())
    private var searchFailed by mutableStateOf(false)
    private var lookupFailed by mutableStateOf(false)
    private var mapOpen by mutableStateOf(false)
    private var picked: AddressSuggestion? = null
    private var retries = 0

    private fun online(connected: Boolean) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (connected) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }

    private fun show(busy: Boolean = false, block: () -> Unit) {
        createUiTestSession(localMode = true).use { handle ->
            handle.session.runtime.state.busy = busy
            compose.setContent {
                OliveUiTestHost {
                    IncidentPlaceCard(
                        session = handle.session,
                        incidentLocation = "",
                        incidentLatitude = null,
                        incidentLongitude = null,
                        incidentMapOpen = mapOpen,
                        locationSuggestions = suggestions,
                        locationSearchFailed = searchFailed,
                        currentLocationPoint = null,
                        locationLookupFailed = lookupFailed,
                        mapTitleFocus = remember { FocusRequester() },
                        onLocationChange = {},
                        onSelectSuggestion = { picked = it },
                        onRetryLocationSearch = { retries++ },
                        onToggleMap = { mapOpen = !mapOpen },
                        onPickMapPoint = { _, _ -> },
                    )
                }
            }
            block()
        }
    }

    @Test
    fun suggestionsShowBothLinesAndHandBackTheChosenOne() {
        val full = AddressSuggestion("1", "1 Example Road", "Halifax", DeliveryAddress(city = "Halifax"))
        val short = AddressSuggestion("2", "Example Park", "", DeliveryAddress())
        suggestions = listOf(full, short)
        show {
            compose.onNodeWithText("Example Park").assertExists()
            compose.onNodeWithText("1 Example Road, Halifax").performClick()
            compose.runOnIdle { assertEquals(full, picked) }
        }
    }

    @Test
    fun aFailedSearchSaysWhetherThePhoneIsOfflineAndOffersRetry() {
        online(false)
        searchFailed = true
        show {
            compose.onNodeWithText(text(R.string.ft_address_offline)).assertExists()
            compose.onNodeWithText(text(R.string.retry)).performClick()
            compose.runOnIdle {
                assertEquals(1, retries)
                online(true)
                searchFailed = false
            }
            compose.runOnIdle { searchFailed = true }
            compose.onNodeWithText(text(R.string.incident_no_address_suggestions)).assertExists()
        }
    }

    @Test
    fun aFailedLocationLookupNamesAMissingPermission() {
        shadowOf(context).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        lookupFailed = true
        show {
            compose.onNodeWithText(text(R.string.ft_location_permission_off)).assertDoesNotExist()
            compose.onNodeWithTag("incident_location_pin").performClick()
            compose.onNodeWithTag("incident_map_title").assertExists()
            compose.onNodeWithText(text(R.string.ft_location_permission_off)).assertExists()
            compose.onNodeWithTag("incident_location_pin").performClick()
            compose.onNodeWithTag("incident_map_title").assertDoesNotExist()
        }
    }

    @Test
    fun theFieldAndPinAreLockedWhileSaving() = show(busy = true) {
        compose.onNodeWithTag("incident_location").assertIsNotEnabled()
        compose.onNodeWithTag("incident_location_pin").assertIsNotEnabled()
    }
}
