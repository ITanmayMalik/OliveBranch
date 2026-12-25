// One saved helper chat and its JSON form. The JSON only ever leaves the phone locked with the account's keys.
package com.olive.app.data.helper

import org.json.JSONArray
import org.json.JSONObject

internal const val HELPER_CHAT_LIMIT = 50
private const val MESSAGE_LIMIT = 60
private const val TEXT_LIMIT = 4_000
private const val CHAT_BYTES_LIMIT = 200_000

/**
 * A stored bubble. Page cards and actions are not kept, because they would be out of date when read again.
 * Hotline numbers and the urgent mark are kept so a safety reply stays a safety reply.
 */
internal data class HelperSavedMessage(
    val fromUser: Boolean,
    val text: String,
    val modelText: String? = null,
    val urgent: Boolean = false,
    val hotlines: List<HelperHotline> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("fromUser", fromUser)
        .put("text", text)
        .put("urgent", urgent)
        .putOpt("modelText", modelText)
        .put("hotlines", JSONArray().also { list ->
            hotlines.forEach {
                list.put(
                    JSONObject().put("name", it.name).put("phone", it.phone).put("detail", it.detail)
                        .put("region", it.region).put("crisis", it.crisis).put("city", it.city),
                )
            }
        })

    companion object {
        fun fromJson(value: JSONObject): HelperSavedMessage {
            val lines = value.optJSONArray("hotlines") ?: JSONArray()
            return HelperSavedMessage(
                fromUser = value.getBoolean("fromUser"),
                text = value.getString("text"),
                modelText = if (value.has("modelText")) value.getString("modelText") else null,
                urgent = value.optBoolean("urgent"),
                hotlines = (0 until lines.length()).map(lines::getJSONObject).map {
                    HelperHotline(
                        it.getString("name"), it.getString("phone"), it.optString("detail"), it.optString("region"),
                        it.optBoolean("crisis"), it.optString("city"),
                    )
                },
            )
        }
    }
}

internal data class HelperChatRecord(
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** The first question, kept even if older messages are trimmed away. */
    val title: String,
    val messages: List<HelperSavedMessage>,
) {
    /** Keeps a chat small enough for one cloud record by dropping its oldest messages. */
    fun trimmed(): HelperChatRecord {
        var kept = messages.takeLast(MESSAGE_LIMIT).map {
            it.copy(text = it.text.take(TEXT_LIMIT), modelText = it.modelText?.take(TEXT_LIMIT))
        }
        while (kept.size > 1 && copy(messages = kept).toJson().toString().toByteArray().size > CHAT_BYTES_LIMIT) {
            kept = kept.drop(1)
        }
        return copy(title = title.take(TEXT_LIMIT), messages = kept)
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("createdAt", createdAt)
        .put("updatedAt", updatedAt)
        .put("title", title)
        .put("messages", JSONArray().also { list -> messages.forEach { list.put(it.toJson()) } })

    companion object {
        fun fromJson(value: JSONObject): HelperChatRecord {
            val list = value.getJSONArray("messages")
            return HelperChatRecord(
                value.getString("id"), value.getLong("createdAt"), value.getLong("updatedAt"), value.optString("title"),
                (0 until list.length()).map { HelperSavedMessage.fromJson(list.getJSONObject(it)) },
            )
        }
    }
}
