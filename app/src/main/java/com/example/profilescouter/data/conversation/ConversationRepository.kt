/*
 * 会話履歴の通信と、人物一覧・顔アイコン・送信待ち音声の端末保存をまとめて扱う。
 */
package com.example.profilescouter.data.conversation

import com.example.profilescouter.core.camera.bitmapToJpeg
import com.example.profilescouter.model.ConversationEntry
import com.example.profilescouter.model.Encounter
import com.example.profilescouter.model.ConversationPage
import com.example.profilescouter.model.CachedConversationHistory
import com.example.profilescouter.model.PendingConversation

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class ConversationRepository(private val directory: File) {
    constructor(context: Context) : this(File(context.noBackupFilesDir, "conversations"))
    init { directory.mkdirs() }
    private val state by lazy { AtomicFile(File(directory, "state.json")) }
    private val historyLock = Any()
    fun upload(item: PendingConversation, onSent: () -> Unit): ConversationEntry {
        val client = ConversationClient(item.server)
        val uploaded = client.upload(item, audio(item.id), onSent)
        // 要約を受信済みなら、キャッシュ保存の成否で音声を再送しない。
        runCatching { rememberResult(item, uploaded) }
        // 古い再送で他の端末の新しい会話を上書きしない。
        val latest = runCatching { client.history(item.personId) }.getOrNull()
        if (latest != null) runCatching { saveHistory(item.server, item.personId, latest, append = false) }
        return latest?.entries?.firstOrNull() ?: uploaded
    }
    suspend fun history(server: String, personId: Long, before: String?) = withContext(Dispatchers.IO) {
        val page = ConversationClient(server).history(personId, before)
        ensureActive()
        saveHistory(server, personId, page, append = before != null)
    }
    suspend fun cachedHistory(server: String, personId: Long) = withContext(Dispatchers.IO) {
        readHistory(server, personId)
    }
    suspend fun personExists(server: String, personId: Long) = withContext(Dispatchers.IO) {
        try { ConversationClient(server).history(personId, limit = 1); true }
        catch (_: RegisteredPersonMissingException) { false }
    }
    fun removePersonCache(server: String, personId: Long) = synchronized(historyLock) {
        personFile(server, personId, "history", "json").delete()
        avatar(server, personId).delete()
    }
    fun findResult(item: PendingConversation): ConversationEntry? {
        val entry = ConversationClient(item.server).findResult(item)
        if (entry != null) runCatching { rememberResult(item, entry) }
        return entry
    }

    private fun readHistory(server: String, personId: Long): CachedConversationHistory? = synchronized(historyLock) {
        runCatching {
            val json = JSONObject(personFile(server, personId, "history", "json").readText())
            require(json.getLong("person_id") == personId)
            val entries = json.getJSONArray("conversations").let { array ->
                (0 until array.length()).map { parseConversation(array.getJSONObject(it)) }
            }
            require(entries.all { it.personId == personId })
            CachedConversationHistory(entries, if (json.isNull("next_cursor")) null else json.getString("next_cursor"),
                json.getLong("fetched_at_ms"))
        }.getOrNull()
    }

    private fun saveHistory(server: String, personId: Long, page: ConversationPage, append: Boolean): CachedConversationHistory = synchronized(historyLock) {
        val previous = if (append) readHistory(server, personId)?.entries.orEmpty() else emptyList()
        val entries = (page.entries + previous).distinctBy { it.id }
            .sortedWith(compareByDescending<ConversationEntry> { it.endedAt }.thenByDescending { it.id })
        require(entries.all { it.personId == personId })
        val snapshot = CachedConversationHistory(entries, page.next, System.currentTimeMillis())
        val json = JSONObject().put("person_id", personId).put("fetched_at_ms", snapshot.fetchedAt)
            .put("next_cursor", snapshot.next ?: JSONObject.NULL)
            .put("conversations", JSONArray(entries.map { entry -> JSONObject()
                .put("conversation_id", entry.id).put("person_id", entry.personId)
                .put("started_at_ms", entry.startedAt).put("ended_at_ms", entry.endedAt).put("summary", entry.summary) }))
        val temp = File.createTempFile("history-", ".tmp", directory)
        try {
            temp.writeText(json.toString())
            Files.move(temp.toPath(), personFile(server, personId, "history", "json").toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
        snapshot
    }

    private fun rememberResult(item: PendingConversation, entry: ConversationEntry) = synchronized(historyLock) {
        val old = readHistory(item.server, item.personId)
        saveHistory(item.server, item.personId, ConversationPage(listOf(entry), old?.next), append = true)
    }
    fun audio(id: String): File {
        require(java.util.UUID.fromString(id).toString() == id)
        return File(directory, "$id.m4a")
    }
    fun avatar(server: String, personId: Long) = personFile(server, personId, "recognized-face", "jpg")
    private fun personFile(server: String, personId: Long, prefix: String, extension: String): File {
        require(personId > 0)
        val key = java.security.MessageDigest.getInstance("SHA-256").digest(server.toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return File(directory, "$prefix-$key-$personId.$extension")
    }
    fun saveAvatar(server: String, personId: Long, jpeg: ByteArray) {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "顔写真を画像として読み込めません" }
        val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 1 }
        while (maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 576) options.inSampleSize *= 2
        val image = requireNotNull(android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)) {
            "顔写真を画像として読み込めません"
        }
        val file = AtomicFile(avatar(server, personId))
        try {
            val bytes = bitmapToJpeg(image, maxEdge = 144)
            val output = file.startWrite()
            try { output.write(bytes); file.finishWrite(output) }
            catch (error: Exception) { file.failWrite(output); throw error }
        } finally { image.recycle() }
    }
    private fun read(): JSONObject = try {
        state.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
    } catch (_: Exception) { JSONObject() }
    fun encounters(): List<Encounter> {
        val list = read().optJSONArray("encounters") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i -> runCatching {
            val j = list.getJSONObject(i)
            Encounter(j.getLong("personId"), j.getString("name"), j.getString("server"), j.getLong("lastSeen"),
                j.optString("affiliation"), j.optString("bio"))
        }.getOrNull() }
    }
    fun pending(): List<PendingConversation> {
        val list = read().optJSONArray("pending") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i -> runCatching {
            val j = list.getJSONObject(i)
            PendingConversation(j.getString("id"), j.getLong("personId"), j.getString("name"),
                j.getString("server"), j.getLong("startedAt"), j.getLong("endedAt"),
                if (j.isNull("error")) null else j.getString("error"),
                j.optBoolean("awaitingResult", true))
        }.getOrNull() }.filter { runCatching { audio(it.id).isFile }.getOrDefault(false) }
    }
    fun save(encounters: List<Encounter>, pending: List<PendingConversation>) {
        val json = JSONObject().put("encounters", JSONArray(encounters.map { p -> JSONObject()
            .put("personId", p.personId).put("name", p.name).put("server", p.server).put("lastSeen", p.lastSeen)
            .put("affiliation", p.affiliation).put("bio", p.bio) }))
            .put("pending", JSONArray(pending.map { p -> JSONObject().put("id", p.id).put("personId", p.personId)
                .put("name", p.name).put("server", p.server).put("startedAt", p.startedAt)
                .put("endedAt", p.endedAt).put("error", p.error ?: JSONObject.NULL)
                .put("awaitingResult", p.awaitingResult) }))
        val stream = state.startWrite()
        try { stream.write(json.toString().toByteArray(Charsets.UTF_8)); state.finishWrite(stream) }
        catch (error: Exception) { state.failWrite(stream); throw error }
    }
}
