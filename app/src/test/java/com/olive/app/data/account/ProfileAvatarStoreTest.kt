package com.olive.app.data.account

import com.olive.app.security.JsonVault
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProfileAvatarStoreTest {
    private class MemoryVault : JsonVault {
        private var value = JSONObject()
        override fun read() = JSONObject(value.toString())
        override fun update(change: (JSONObject) -> Unit) { value = read().also(change) }
        override fun clear() { value = JSONObject() }
    }

    @Test
    fun accountsKeepTheirOwnChoicesAcrossStoreInstancesAndResetIndependently() {
        val vault = MemoryVault()
        val store = ProfileAvatarStore(vault)
        assertEquals(ProfileAvatar(), store.read("account-a"))
        store.save("account-a", ProfileAvatar(2, "leaf"))
        store.save("account-b", ProfileAvatar(4, "star"))
        val reopened = ProfileAvatarStore(vault)
        assertEquals(ProfileAvatar(2, "leaf"), reopened.read("account-a"))
        assertEquals(ProfileAvatar(4, "star"), reopened.read("account-b"))
        assertEquals(ProfileAvatar(), reopened.read("account-c"))
        reopened.save("account-a", ProfileAvatar())
        assertEquals(ProfileAvatar(), store.read("account-a"))
        assertEquals(ProfileAvatar(4, "star"), store.read("account-b"))
    }

    @Test
    fun blankAccountCannotWriteAnAvatar() {
        val vault = MemoryVault()
        val store = ProfileAvatarStore(vault)
        assertThrows(IllegalArgumentException::class.java) { store.save("  ", ProfileAvatar(1, "leaf")) }
        assertEquals(0, vault.read().length())
    }
}
