package com.olive.app.data.messaging

import com.olive.app.security.EncryptionUtils
import org.json.JSONObject
import java.util.Base64
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Current send key plus earlier keys, held in memory; the serialized history is encrypted by the current key. */
internal class HistoryRoomKey(
    private val current: SecretKey,
    val generation: Long,
    val previous: Map<Long, SecretKey>,
    val encryptedHistory: String,
) : SecretKey {
    override fun getAlgorithm(): String = current.algorithm
    override fun getFormat(): String = current.format
    override fun getEncoded(): ByteArray = current.encoded
}

internal val SecretKey.chatGeneration: Long get() = (this as? HistoryRoomKey)?.generation ?: 0L

internal fun SecretKey.atGeneration(generation: Long): SecretKey =
    if (generation == chatGeneration) this
    else (this as? HistoryRoomKey)?.previous?.get(generation)
        ?: error("Conversation history key unavailable")

internal fun restoreChatKey(key: SecretKey, generation: Long, encryptedHistory: String): HistoryRoomKey {
    require(generation >= 0)
    val previous = if (encryptedHistory.isBlank()) emptyMap() else {
        val json = JSONObject(EncryptionUtils.decryptText(encryptedHistory, key))
        json.keys().asSequence().associate { name ->
            val epoch = name.toLong()
            require(epoch >= 0 && epoch < generation)
            val bytes = Base64.getDecoder().decode(json.getString(name))
            try {
                require(bytes.size == 32)
                epoch to SecretKeySpec(bytes, "AES")
            } finally { bytes.fill(0) }
        }
    }
    return HistoryRoomKey(key, generation, previous, encryptedHistory)
}

internal fun changeChatKey(previous: SecretKey, generation: Long): HistoryRoomKey {
    require(generation > previous.chatGeneration)
    val history = (previous as? HistoryRoomKey)?.previous.orEmpty() + (previous.chatGeneration to SecretKeySpec(previous.encoded, "AES"))
    val next = EncryptionUtils.generateSymmetricKey()
    val encoded = JSONObject()
    history.forEach { (epoch, key) -> encoded.put(epoch.toString(), Base64.getEncoder().encodeToString(key.encoded)) }
    val encrypted = EncryptionUtils.encryptText(encoded.toString(), next)
    return HistoryRoomKey(next, generation, history, encrypted)
}

/** Reactions added after a change use the current key, including reactions to an old message. */
internal fun decryptChatReaction(value: String, key: SecretKey, messageGeneration: Long): String {
    val prefix = value.substringBefore(':', "")
    val epoch = prefix.toLongOrNull()
    return if (epoch != null) EncryptionUtils.decryptText(value.substringAfter(':'), key.atGeneration(epoch))
    else EncryptionUtils.decryptText(value, key.atGeneration(messageGeneration))
}

internal fun ChatConversation.withRoomKey(key: SecretKey) = copy(
    keyGeneration = key.chatGeneration, roomKeyGeneration = key.chatGeneration,
    keyHistory = (key as? HistoryRoomKey)?.encryptedHistory.orEmpty(),
)
