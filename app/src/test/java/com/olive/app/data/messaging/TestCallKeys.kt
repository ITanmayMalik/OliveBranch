package com.olive.app.data.messaging

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/** Call keys kept in memory, so tests never reach Firebase. */
class TestCallKeys(first: VoipCallKey? = VoipCallKey(0, "secret-0")) : VoipCallKeys {
    val shared = MutableStateFlow(first)
    val replaced = mutableListOf<Int>()
    var failure: Exception? = null
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun create(conversationId: String): String {
        hold?.await()
        failure?.let { throw it }
        return "test-call-key"
    }

    override fun observe(conversationId: String, callKey: String): Flow<VoipCallKey> = shared.filterNotNull()

    override suspend fun replace(conversationId: String, callKey: String, epoch: Int) {
        failure?.let { throw it }
        replaced += epoch
        shared.value = VoipCallKey(epoch + 1, "secret-${epoch + 1}")
    }
}
