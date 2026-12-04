/*
 * 仮HTTPサーバーと端末相当の一時フォルダで、履歴キャッシュの永続化・切断時の保持・更新を検証する。
 */
package com.example.profilescouter.data.conversation

import com.example.profilescouter.model.Encounter
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationHistoryTest {
    @get:Rule val files = TemporaryFolder()

    private fun entry(end: Long, summary: String = "会話の内容"): JSONObject = JSONObject()
        .put("conversation_id", UUID.randomUUID().toString()).put("person_id", 7)
        .put("started_at_ms", 1000).put("ended_at_ms", end).put("summary", summary)

    private fun page(entries: List<JSONObject>, next: String? = null): JSONObject = JSONObject()
        .put("person_id", 7).put("conversations", JSONArray(entries)).put("next_cursor", next ?: JSONObject.NULL)

    @Test fun receivedHistorySurvivesRestartAndFailedRefresh() {
        val summary = "会話の内容を端末に保存します。".repeat(12)
        val item = entry(3000, summary)
        server(listOf(page(listOf(item)))) { base, disconnect ->
            val directory = files.newFolder()
            val person = Encounter(7, "テスト人物", base, 0)
            val repository = ConversationRepository(directory)
            assertNull(repository.cachedHistory(person))
            val received = repository.history(person, null)
            assertTrue(received.fetchedAt > 0)
            disconnect()
            val reopened = ConversationRepository(directory)
            assertEquals(received, reopened.cachedHistory(person))
            assertEquals(summary, reopened.cachedHistory(person)!!.entries.single().summary)
            try { reopened.history(person, null); fail("Offline refresh succeeded") }
            catch (_: java.io.IOException) { }
            assertEquals(received, reopened.cachedHistory(person))
        }
    }

    @Test fun historyIsSeparatedByPersonAndServer() {
        server(listOf(page(listOf(entry(2000))))) { base, _ ->
            val repository = ConversationRepository(files.newFolder())
            val person = Encounter(7, "テスト人物", base, 0)
            repository.history(person, null)
            assertNotNull(repository.cachedHistory(person))
            assertNull(repository.cachedHistory(person.copy(personId = 8)))
            assertNull(repository.cachedHistory(person.copy(server = "http://other-pc:8000")))
        }
    }

    @Test fun downloadedPagesAreCachedWithoutDuplicateConversations() {
        val first = entry(4000)
        val boundary = entry(3000, "更新前")
        val updated = JSONObject(boundary.toString()).put("summary", "更新後")
        val oldest = entry(2000)
        server(listOf(page(listOf(first, boundary), boundary.getString("conversation_id")), page(listOf(updated, oldest)))) { base, _ ->
            val repository = ConversationRepository(files.newFolder())
            val person = Encounter(7, "テスト人物", base, 0)
            val latest = repository.history(person, null)
            val all = repository.history(person, latest.next)
            assertEquals(listOf(4000L, 3000L, 2000L), all.entries.map { it.endedAt })
            assertEquals("更新後", all.entries[1].summary)
            assertNull(all.next)
            assertEquals(all, repository.cachedHistory(person))
        }
    }

    @Test fun successfulRefreshReplacesOldSnapshotIncludingAnEmptyHistory() {
        server(listOf(page(listOf(entry(2000))), page(emptyList()))) { base, _ ->
            val repository = ConversationRepository(files.newFolder())
            val person = Encounter(7, "テスト人物", base, 0)
            assertEquals(1, repository.history(person, null).entries.size)
            val refreshed = repository.history(person, null)
            assertTrue(refreshed.entries.isEmpty())
            assertNotNull(repository.cachedHistory(person))
            assertEquals(refreshed, repository.cachedHistory(person))
        }
    }

    private fun server(pages: List<JSONObject>, block: suspend (String, () -> Unit) -> Unit) = runBlocking {
        val server = ServerSocket(0).apply { soTimeout = 5000 }
        val executor = Executors.newSingleThreadExecutor()
        val serving = executor.submit {
            pages.forEach { page ->
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val reader = socket.getInputStream().bufferedReader()
                    check(reader.readLine().startsWith("GET /persons/7/conversations?"))
                    while (!reader.readLine().isNullOrEmpty()) { }
                    val bytes = page.toString().toByteArray(Charsets.UTF_8)
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes); flush()
                    }
                }
            }
        }
        try {
            block("http://127.0.0.1:${server.localPort}") { server.close() }
            serving.get(5, TimeUnit.SECONDS)
        } finally { server.close(); executor.shutdownNow() }
    }
}
