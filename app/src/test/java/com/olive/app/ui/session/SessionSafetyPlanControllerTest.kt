package com.olive.app.ui.session

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.*
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SafePage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionSafetyPlanControllerTest {
    private fun plan(owner: String = "owner") = SafetyPlan(
        owner, "Sample owner", mapOf(
            "primary_documents" to SafetyField("Identification", 2),
            "primary_grab" to SafetyField("Emergency bag", 1),
        ),
    )

    @Test
    fun successfulConsultationRefreshPrunesRevokedPlansAndARecoveryFailureKeepsTheIndex() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            val connectivity = mock(ConnectivityManager::class.java)
            val network = mock(Network::class.java)
            val capabilities = mock(NetworkCapabilities::class.java)
            doReturn(connectivity).`when`(fixture.application).getSystemService(Context.CONNECTIVITY_SERVICE)
            `when`(connectivity.activeNetwork).thenReturn(network)
            `when`(connectivity.getNetworkCapabilities(network)).thenReturn(capabilities)
            `when`(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)).thenReturn(true)
            `when`(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)).thenReturn(true)
            val repository = mock(SafetyPlanRepository::class.java)
            val next = SafetyConsultation("current", "Synthetic current owner", "ticket", "staff")
            `when`(repository.consultations()).thenReturn(false to listOf(next))
            val store = SafetyPlanStore(fixture.application, false)
            store.write("owner", "current", plan("current"))
            store.write("owner", "revoked", plan("revoked"))
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            controller.refreshConsultations()
            assertFalse(controller.loadingAccess)
            assertFalse(controller.available)
            assertEquals(listOf(next), controller.consultations)
            // Staff and administrators open plans through the server, so no copy stays on the phone.
            assertTrue(store.all("owner").isEmpty())

            controller.refreshConsultations(force = false)
            verify(repository).consultations()
            `when`(repository.consultations()).thenThrow(IllegalStateException("Temporary fixture failure"))
            controller.refreshConsultations()
            assertEquals(listOf(next), controller.consultations)
            assertEquals(R.string.safety_sync_error, controller.error)
            controller.close(preserveAdminIndex = true)
            assertEquals(listOf(next), controller.consultations)
            controller.close()
            assertTrue(controller.consultations.isEmpty())
        }
    }

    @Test
    fun pendingEditsRemainDurableWhenRemoteUpdatesAnotherSection() = runBlocking<Unit> {
        SessionRuntimeFixture().use { fixture ->
            val runtime = fixture.runtime
            runtime.state.page = SafePage.SafetyPlan
            val repository = mock(SafetyPlanRepository::class.java)
            val listener = mock(ListenerRegistration::class.java)
            var update: ((SafetyPlan) -> Unit)? = null
            doAnswer { invocation ->
                update = invocation.getArgument(1)
                listener
            }.`when`(repository).observe(eq("owner") ?: "", any<(SafetyPlan) -> Unit>() ?: {},
                any<(Exception) -> Unit>() ?: {})
            val store = SafetyPlanStore(fixture.application, false)
            store.write("owner", "owner", plan())
            val controller = SessionSafetyPlans(runtime) { repository }
            val lease = Any()
            controller.open("owner", "Sample owner", emptyMap(), lease)
            assertFalse(controller.loadingPlan)
            assertEquals("Identification", controller.plan?.fields?.get("primary_documents")?.value)

            controller.edit("primary_documents", "My identification")
            fixture.await { controller.saving == 0 }
            assertEquals("My identification", store.read("owner", "owner")?.fields?.get("primary_documents")?.value)
            assertTrue(controller.plan?.pending == true)
            update?.invoke(plan().copy(fields = plan().fields + ("primary_grab" to SafetyField("Updated bag", 2))))
            fixture.await { controller.plan?.fields?.get("primary_grab")?.value == "Updated bag" }
            assertEquals("My identification", controller.plan?.fields?.get("primary_documents")?.value)
            controller.edit("unknown-field", "Invalid")
            assertFalse(controller.plan!!.fields.containsKey("unknown-field"))
            controller.close(Any())
            assertNotNull(controller.plan)
            controller.close(lease)
            assertNull(controller.plan)
            verify(listener).remove()
        }
    }

    private fun section(key: String, text: String, revision: Long = 1, until: Long = 0L) = OpenedPlanSection(
        SafetyPlan("person", "Person", mapOf(key to SafetyField(text, revision, mutationId = "server"))), emptyList(), until,
    )

    private fun refusal(code: FirebaseFunctionsException.Code, reason: String? = null) =
        mock(FirebaseFunctionsException::class.java).also {
            `when`(it.code).thenReturn(code)
            `when`(it.details).thenReturn(reason?.let { value -> mapOf("reason" to value) })
        }

    @Test
    fun staffOpenOneSectionAtATimeAndKeepNothingOnThePhone() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.STAFF).use { fixture ->
            val repository = mock(SafetyPlanRepository::class.java)
            `when`(repository.openSection("person", "primary_travel", null)).thenReturn(section("primary_travel", "Bus"))
            `when`(repository.openSection("person", "primary_grab", null)).thenReturn(section("primary_grab", "Bag"))
            var signal: (() -> Unit)? = null
            doAnswer { signal = it.getArgument(1); mock(ListenerRegistration::class.java) }
                .`when`(repository).observeAccess(eq("owner") ?: "", any<() -> Unit>() ?: {})
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            val lease = Any()
            controller.showSection("person", "primary_travel", lease)
            assertEquals("primary_travel", controller.uiState.value.organization.section)
            assertEquals(setOf("primary_travel"), controller.plan?.fields?.keys)
            assertFalse(controller.plan!!.pending)

            controller.showSection("person", "primary_grab", lease)
            assertEquals(setOf("primary_grab"), controller.plan?.fields?.keys)
            verify(repository, never()).observe(any() ?: "", any<(SafetyPlan) -> Unit>() ?: {}, any<(Exception) -> Unit>() ?: {})

            // The access signal loads the open section again.
            `when`(repository.openSection("person", "primary_grab", null)).thenReturn(section("primary_grab", "New bag", 2))
            signal?.invoke()
            fixture.await { controller.plan?.fields?.get("primary_grab")?.value == "New bag" }

            // A lost connection keeps the section but reports it.
            `when`(repository.openSection("person", "primary_grab", null)).thenAnswer { throw IllegalStateException("Offline") }
            signal?.invoke()
            fixture.await { controller.error == R.string.safety_sync_error }
            assertEquals("New bag", controller.plan?.fields?.get("primary_grab")?.value)

            val denied = refusal(FirebaseFunctionsException.Code.PERMISSION_DENIED)
            doAnswer { throw denied }.`when`(repository).openSection("person", "primary_grab", null)
            signal?.invoke()
            fixture.await { controller.plan == null }
            assertEquals(R.string.safety_access_revoked, controller.error)
            assertTrue(SafetyPlanStore(fixture.application, false).all("owner").isEmpty())
            controller.close()
        }
    }

    @Test
    fun staffEditsAreSentAloneAndOnceMoreWhenThePlanIsClosed() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.STAFF).use { fixture ->
            val repository = mock(SafetyPlanRepository::class.java)
            `when`(repository.openSection("person", "primary_travel", null)).thenReturn(section("primary_travel", "Bus"))
            val sent = mutableListOf<SafetyPlan>()
            doAnswer { call ->
                val plan = call.getArgument<SafetyPlan>(0)
                sent += plan
                plan.copy(fields = plan.fields.mapValues { it.value.copy(revision = it.value.revision + 1, baseValue = null) })
            }.`when`(repository).syncChanges(any<SafetyPlan>() ?: plan())
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            controller.showSection("person", "primary_travel", Any())
            controller.edit("primary_travel", "Train")
            assertTrue(controller.plan!!.pending)
            controller.flushEdits()
            fixture.await { controller.plan?.pending == false && !controller.syncing }
            assertEquals("Train", sent.single().fields.getValue("primary_travel").value)
            assertEquals(2L, controller.plan?.fields?.get("primary_travel")?.revision)

            controller.edit("primary_travel", "Taxi")
            controller.close()
            fixture.await { sent.size == 2 }
            assertEquals("Taxi", sent.last().fields.getValue("primary_travel").value)
            assertNull(controller.plan)
        }
    }

    @Test
    fun anUnassignedAdministratorGivesAReasonAndCanOnlyRead() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            val repository = mock(SafetyPlanRepository::class.java)
            val reasonNeeded = refusal(FirebaseFunctionsException.Code.FAILED_PRECONDITION, "REASON_REQUIRED")
            val noEmergency = refusal(FirebaseFunctionsException.Code.FAILED_PRECONDITION, "NO_OPEN_EMERGENCY")
            doAnswer { throw reasonNeeded }.`when`(repository).openSection("person", "primary_travel", null)
            val until = System.currentTimeMillis() + 60_000
            `when`(repository.openSection("person", "primary_travel", "Checking the safe place"))
                .thenReturn(section("primary_travel", "Bus", until = until))
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            val lease = Any()
            controller.showSection("person", "primary_travel", lease)
            assertTrue(controller.uiState.value.organization.reasonNeeded)
            assertNull(controller.error)
            assertNull(controller.plan)

            controller.showSection("person", "primary_travel", lease, "Checking the safe place")
            assertEquals(until, controller.uiState.value.organization.emergencyUntil)
            controller.edit("primary_travel", "Changed")
            assertEquals("Bus", controller.plan?.fields?.get("primary_travel")?.value)
            assertFalse(controller.plan!!.pending)

            doAnswer { throw noEmergency }.`when`(repository).openSection("person", "primary_grab", null)
            controller.showSection("person", "primary_grab", lease)
            assertNull(controller.plan)
            assertEquals(R.string.plan_access_no_emergency, controller.error)
            controller.close()
        }
    }

    @Test
    fun acceptingIncomingConflictReplacesOnlyTheConflictingField() = runBlocking<Unit> {
        SessionRuntimeFixture().use { fixture ->
            val runtime = fixture.runtime
            runtime.state.page = SafePage.SafetyPlan
            val repository = mock(SafetyPlanRepository::class.java)
            val controller = SessionSafetyPlans(runtime) { repository }
            val store = SafetyPlanStore(fixture.application, false)
            val conflicting = plan().copy(fields = plan().fields + (
                "primary_documents" to SafetyField("My wording", 2, mutationId = "local",
                    conflictValue = "Incoming wording", conflictRevision = 3)
            ))
            store.write("owner", "owner", conflicting)
            `when`(repository.observe(eq("owner") ?: "", any<(SafetyPlan) -> Unit>() ?: {},
                any<(Exception) -> Unit>() ?: {})).thenReturn(mock(ListenerRegistration::class.java))
            controller.open("owner", "Sample owner", emptyMap(), Any())
            assertTrue(controller.plan!!.hasConflicts)
            controller.resolve("primary_documents", keepMine = false)
            fixture.await { controller.saving == 0 }
            val resolved = requireNotNull(controller.plan)
            assertEquals(SafetyField("Incoming wording", 3), resolved.fields.getValue("primary_documents"))
            assertEquals(SafetyField("Emergency bag", 1), resolved.fields.getValue("primary_grab"))
            assertFalse(resolved.hasConflicts)
            controller.close()
        }
    }

    @Test
    fun sharedPlanPermissionLossRemovesTheCachedCopyAndLateListenerUpdatesAreIgnored() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.SAFE_CONTACT).use { fixture ->
            fixture.runtime.state.page = SafePage.SafetyPlan
            val repository = mock(SafetyPlanRepository::class.java)
            var update: ((SafetyPlan) -> Unit)? = null
            var fail: ((Exception) -> Unit)? = null
            `when`(repository.observe(eq("shared-owner") ?: "", any<(SafetyPlan) -> Unit>() ?: {},
                any<(Exception) -> Unit>() ?: {})).thenAnswer { invocation ->
                    update = invocation.getArgument(1)
                    fail = invocation.getArgument(2)
                    mock(ListenerRegistration::class.java)
                }
            val store = SafetyPlanStore(fixture.application, false)
            store.write("owner", "shared-owner", plan("shared-owner"))
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            controller.open("shared-owner", "Sample owner", emptyMap(), Any())
            controller.edit("primary_documents", "Disallowed edit")
            assertEquals("Identification", controller.plan?.fields?.get("primary_documents")?.value)
            fail?.invoke(FirebaseFirestoreException("Access removed", FirebaseFirestoreException.Code.PERMISSION_DENIED))
            fixture.await {
                controller.plan == null && controller.error == R.string.safety_access_revoked &&
                    store.read("owner", "shared-owner") == null
            }
            controller.close()
            update?.invoke(plan("shared-owner"))
            fixture.await { controller.saving == 0 }
            assertNull(controller.plan)
            assertNull(store.read("owner", "shared-owner"))
        }
    }

    @Test
    fun sharedContactAndStaffAvailabilityChangesAreBoundToTheCurrentRole() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.SAFE_CONTACT).use { fixture ->
            fixture.runtime.state.page = SafePage.SafetyPlan
            val repository = mock(SafetyPlanRepository::class.java)
            val shared = listOf(SharedSafetyPlan("person", "Person fixture", 10))
            `when`(repository.sharedWithMe()).thenReturn(shared)
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            controller.refreshSharedPlans()
            fixture.await { !controller.loadingAccess }
            assertEquals(shared, controller.sharedPlans)
            controller.changeAvailability(false)
            verify(repository, never()).available(false)
            controller.close()
        }
        SessionRuntimeFixture(AccountRole.STAFF).use { fixture ->
            val repository = mock(SafetyPlanRepository::class.java)
            val controller = SessionSafetyPlans(fixture.runtime) { repository }
            controller.changeAvailability(false)
            assertFalse(controller.available)
            fixture.await { !controller.savingAvailability }
            verify(repository).available(false)
            `when`(repository.available(true)).thenAnswer { throw IllegalStateException("Service unavailable") }
            controller.changeAvailability(true)
            fixture.await { !controller.savingAvailability && controller.error != null }
            assertFalse(controller.available)
            assertEquals(R.string.safety_sync_error, controller.error)
            controller.close()
        }
    }

    @Test
    fun resolvePendingProposalConsultAttachDocumentsAndFlushWorkAcrossNetworkStates() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.USER).use { fixture ->
            val runtime = fixture.runtime
            runtime.state.page = SafePage.SafetyPlan
            val repository = mock(SafetyPlanRepository::class.java)
            val docsRepo = mock(SafetyDocumentDataSource::class.java)
            val fields = mapOf(
                "primary_documents" to SafetyField(
                    writeSafetyChecklist(listOf(SafetyChecklistItem("row-1", "Passport"))),
                    revision = 2,
                ),
            )
            val conflictPlan = plan().copy(
                fields = fields,
                pendingConflicts = mapOf("primary_documents" to SafetyConflict("Incoming", "mut-1")),
                consultationConversationId = "chat-consult",
                staffUid = "staff-1",
                safeContactUids = listOf("safe-1"),
            )
            val store = SafetyPlanStore(fixture.application, false)
            store.write("owner", "owner", conflictPlan)
            `when`(repository.observe(eq("owner") ?: "", any<(SafetyPlan) -> Unit>() ?: {}, any<(Exception) -> Unit>() ?: {}))
                .thenReturn(mock(ListenerRegistration::class.java))
            `when`(repository.observeAccess(eq("owner") ?: "", any<() -> Unit>() ?: {})).thenReturn(mock(ListenerRegistration::class.java))
            `when`(repository.sync(any<SafetyPlan>() ?: conflictPlan, any())).thenReturn(conflictPlan)
            `when`(repository.consult("request")).thenReturn(conflictPlan)
            `when`(repository.mediaRecipients()).thenReturn(mapOf("staff-1" to "staff_user"))
            `when`(repository.shareContacts(emptyList())).thenReturn(conflictPlan)
            `when`(repository.observeRecipientDevices(emptyList()) {}).thenReturn(listOf(mock(ListenerRegistration::class.java)))
            val doc = SafetyDocument(
                "doc-1", "owner", "", "Passport.pdf", "application/pdf", listOf("owner"),
                tags = listOf(safetyChecklistAttachmentTag("primary_documents", "row-1")),
            )
            `when`(docsRepo.getFor("owner", "doc-1")).thenReturn(doc)
            `when`(fixture.messaging.listConversations("owner")).thenReturn(emptyList())

            val controller = SessionSafetyPlans(runtime) { repository }
            controller.observeAccess()
            controller.open("owner", "Owner", emptyMap(), Any())

            controller.resolve("primary_documents", keepMine = true)
            fixture.await { controller.saving == 0 }
            assertEquals(mapOf("staff-1" to "staff_user"), controller.mediaRecipients())
            assertNotNull(controller.observeRecipientDevices(emptyList()) {})
            controller.attachPublishedDocuments(listOf(doc))
            controller.flushEdits()
            controller.retrySave()
            controller.setSupportContact("safe-1")
            controller.shareWithContacts(emptyList())
            controller.consult(stop = false)
            controller.openConsultation("chat-consult")
            fixture.await { controller.saving == 0 }

            controller.close()
        }
    }
}
