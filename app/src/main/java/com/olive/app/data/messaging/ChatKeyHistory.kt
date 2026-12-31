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
    return changeChatKeyFrom(
        (previous as? HistoryRoomKey)?.previous.orEmpty() + (previous.chatGeneration to SecretKeySpec(previous.encoded, "AES")),
        generation,
    )
}

/** Makes the key for a new generation and locks every earlier key under it. */
internal fun changeChatKeyFrom(history: Map<Long, SecretKey>, generation: Long): HistoryRoomKey {
    require(history.keys.all { it < generation })
    val next = EncryptionUtils.generateSymmetricKey()
    val encoded = JSONObject()
    history.forEach { (epoch, key) -> encoded.put(epoch.toString(), Base64.getEncoder().encodeToString(key.encoded)) }
    val encrypted = EncryptionUtils.encryptText(encoded.toString(), next)
    return HistoryRoomKey(next, generation, history, encrypted)
}

/** One replaced state: the copies this device could open for a generation, and that generation's history bundle. */
internal class ArchivedChatKey(val generation: Long, val encryptedHistory: String?, val candidates: List<SecretKey>)

/**
 * Collects every earlier key that this member can still open from the server's archive of replaced keys.
 * A key opened directly wins over a claim in a history bundle, and older records win over newer ones.
 */
internal fun archivedChatKeys(entries: List<ArchivedChatKey>): Map<Long, SecretKey> {
    val known = mutableMapOf<Long, SecretKey>()
    val claims = mutableListOf<Map<Long, SecretKey>>()
    entries.groupBy { it.generation }.toSortedMap().forEach { (generation, copies) ->
        val history = copies.firstNotNullOfOrNull { it.encryptedHistory }.orEmpty()
        // A copy that cannot open its own generation's history is not that generation's key.
        for (key in copies.flatMap { it.candidates }) {
            val opened = runCatching { restoreChatKey(key, generation, history) }.getOrNull() ?: continue
            known[generation] = key
            claims += opened.previous
            break
        }
    }
    claims.forEach { claimed -> claimed.forEach { (generation, key) -> known.getOrPut(generation) { key } } }
    return known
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

/** False when [new] lost or replaced a chat key that [old] held. An ordinary key change keeps every earlier key. */
internal fun keepsEarlierKeys(old: SecretKey, new: SecretKey): Boolean {
    fun keys(key: SecretKey): Map<Long, SecretKey> =
        (key as? HistoryRoomKey)?.let { it.previous + (it.generation to it) } ?: mapOf(0L to key)
    val now = keys(new)
    return keys(old).all { (generation, key) -> now[generation]?.encoded?.contentEquals(key.encoded) == true }
}
