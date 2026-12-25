/*
 * 3方向写真の登録リクエスト、JSON結果の判定、入力不足やサイズ超過の扱いを確認する単体テスト。
 */
package com.example.profilescouter.data.registration

import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.model.validateRegistration

import java.net.ServerSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class RegistrationClientTest {
    @Test fun registersWithoutXSessionAndWithEmptyOptionalFields() {
        updateServer(201, """{"success":true,"person_id":124}""") { client, received ->
            val photos = FaceDirection.entries.associateWith { "JPEG-${it.name}".toByteArray() }
            assertEquals(124L, client.register(" 名前 ", "", "", photos))
            val (headers, body) = received()
            assertTrue(headers.startsWith("POST /register HTTP/1.1"))
            assertFalse(body.contains("registration_id"))
            assertTrue(body.contains("name=\"name\"\r\n\r\n名前\r\n"))
            FaceDirection.entries.forEach { assertTrue(body.contains("name=\"${it.field}\"")) }
        }
    }

    @Test fun updatesExistingPersonWithoutRegisteringAgain() {
        updateServer(200, """{"updated":true,"person_id":123}""") { client, received ->
            client.update(123, " 名前 ", "所属", "自己紹介")
            val (headers, body) = received()
            assertTrue(headers.startsWith("PUT /persons/123/profile HTTP/1.1"))
            assertTrue(headers.contains("application/json"))
            val json = JSONObject(body)
            assertEquals(setOf("name", "department", "description"), json.keys().asSequence().toSet())
            assertEquals("名前", json.getString("name"))
            assertEquals("所属", json.getString("department"))
            assertEquals("自己紹介", json.getString("description"))
        }
    }

    @Test fun differentPersonUpdateReceiptIsRejected() {
        updateServer(200, """{"updated":true,"person_id":999}""") { client, received ->
            assertThrows(IllegalStateException::class.java) { client.update(123, "名前", "", "") }
            received()
        }
    }

    @Test fun unsupportedUpdateDoesNotFallBackToNewRegistration() {
        updateServer(405, """{"detail":"Method Not Allowed"}""") { client, received ->
            assertThrows(IllegalStateException::class.java) { client.update(123, "名前", "", "") }
            assertTrue(received().first.startsWith("PUT /persons/123/profile HTTP/1.1"))
        }
    }

    private fun updateServer(status: Int, response: String,
        block: (RegistrationRepository, () -> Pair<String, String>) -> Unit) {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 5000
        val executor = Executors.newSingleThreadExecutor()
        val received = executor.submit<Pair<String, String>> {
            server.accept().use { socket ->
                socket.soTimeout = 5000
                val input = DataInputStream(socket.getInputStream())
                val headerBytes = ByteArrayOutputStream()
                var tail = 0
                while (true) {
                    val byte = input.readUnsignedByte(); headerBytes.write(byte)
                    tail = (tail shl 8) or byte
                    if (tail == 0x0d0a0d0a) break
                    check(headerBytes.size() < 16000)
                }
                val headers = headerBytes.toString("UTF-8")
                val size = headers.lineSequence().firstOrNull { it.startsWith("Content-Length:", true) }
                    ?.substringAfter(':')?.trim()?.toInt() ?: 0
                val body = ByteArray(size); input.readFully(body)
                val bytes = response.toByteArray(Charsets.UTF_8)
                socket.getOutputStream().use {
                    it.write("HTTP/1.1 $status Result\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    it.write(bytes)
                }
                headers to String(body, Charsets.UTF_8)
            }
        }
        try { block(RegistrationRepository("127.0.0.1:${server.localPort}")) { received.get(5, TimeUnit.SECONDS) } }
        finally { server.close(); executor.shutdownNow() }
    }

    @Test fun postsThreePhotosAndJapaneseFieldsToRegister() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 5000
        val executor = Executors.newSingleThreadExecutor()
        val received = executor.submit<List<String>> {
            server.accept().use { socket ->
                socket.soTimeout = 5000
                val input = DataInputStream(socket.getInputStream())
                val headerBytes = ByteArrayOutputStream()
                var tail = 0
                while (true) {
                    val byte = input.readUnsignedByte()
                    headerBytes.write(byte)
                    tail = (tail shl 8) or byte
                    if (tail == 0x0d0a0d0a) break
                    check(headerBytes.size() < 16000)
                }
                val headers = headerBytes.toString("UTF-8")
                val length = headers.lineSequence().first { it.startsWith("Content-Length:", true) }
                    .substringAfter(':').trim().toInt()
                val body = ByteArray(length)
                input.readFully(body)
                val response = """{"success":true,"person_id":123}""".toByteArray()
                socket.getOutputStream().use {
                    it.write("HTTP/1.1 201 Created\r\nContent-Type: application/json\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    it.write(response)
                }
                listOf(headers, String(body, Charsets.UTF_8))
            }
        }
        try {
            val photos = FaceDirection.entries.associateWith { "JPEG-${it.name}".toByteArray() }
            val id = RegistrationRepository("127.0.0.1:${server.localPort}")
                .register(" 登録テスト ", "情報工学科", "音楽が好き", photos, "test-session-123456")
            val (headers, requestBody) = received.get(5, TimeUnit.SECONDS)
            val contentType = headers.lineSequence().first { it.startsWith("Content-Type:", true) }
                .substringAfter(':').trim()
            assertEquals(123L, id)
            assertTrue(headers.startsWith("POST /register HTTP/1.1"))
            assertTrue(headers.lineSequence().any { it.equals("Accept: application/json", true) })
            assertTrue(contentType.startsWith("multipart/form-data; boundary="))
            assertTrue(requestBody.contains("name=\"name\"\r\n\r\n登録テスト\r\n"))
            assertTrue(requestBody.contains("name=\"affiliation\"\r\n\r\n情報工学科"))
            assertTrue(requestBody.contains("name=\"bio\"\r\n\r\n音楽が好き"))
            assertTrue(requestBody.contains("name=\"registration_id\"\r\n\r\ntest-session-123456"))
            assertTrue(requestBody.contains("name=\"front_image\""))
            assertTrue(requestBody.contains("name=\"left_image\""))
            assertTrue(requestBody.contains("name=\"right_image\""))
            FaceDirection.entries.forEach {
                assertTrue(requestBody.contains("name=\"${it.field}\"; filename="))
                assertTrue(requestBody.contains("JPEG-${it.name}"))
            }
            assertTrue(requestBody.endsWith("--${contentType.substringAfter("boundary=")}--\r\n"))
        } finally { server.close(); executor.shutdownNow() }
    }

    @Test fun htmlSuccessPageIsNotARegistrationReceipt() {
        assertThrows(IllegalStateException::class.java) {
            parseRegistrationResponse(200, "text/html", "<p>登録しました</p>")
        }
    }
    @Test fun malformedReceiptIsNotAccepted() {
        listOf("true", "1.5", "-1", "\"123\"").forEach { id ->
            assertThrows(IllegalStateException::class.java) {
                parseRegistrationResponse(201, "application/json", """{"success":true,"person_id":$id}""")
            }
        }
    }
    @Test fun inputErrorKeepsServerMessage() {
        val error = assertThrows(RegistrationRejected::class.java) {
            parseRegistrationResponse(400, "application/json; charset=utf-8", """{"success":false,"message":"左側面の顔が見つかりません"}""")
        }
        assertEquals("左側面の顔が見つかりません", error.message)
    }
    @Test fun oversizeUsesReadableMessage() {
        val error = assertThrows(RegistrationRejected::class.java) {
            parseRegistrationResponse(413, "application/json", """{"registered":false}""")
        }
        assertTrue(error.message!!.contains("サイズ"))
    }
    @Test fun missingPhotoIsRejectedBeforeNetwork() {
        assertThrows(IllegalArgumentException::class.java) {
            RegistrationRepository("127.0.0.1:1").register("名前", "", "", mapOf(FaceDirection.FRONT to byteArrayOf(1)), "test-session-123456")
        }
    }
    @Test fun webFormLengthLimitsAreSupported() {
        validateRegistration("名".repeat(100), "所".repeat(100), "文".repeat(1000))
        assertThrows(IllegalArgumentException::class.java) { validateRegistration("", "", "") }
        assertThrows(IllegalArgumentException::class.java) { validateRegistration("名前", "", "文".repeat(1001)) }
    }

    @Test fun startsAndroidSessionAtConfiguredServer() {
        updateServer(200, """{"success":true,"registration_id":"test-session-123456"}""") { client, received ->
            val id = client.startXRegistration()
            assertEquals("test-session-123456", id)
            assertTrue(received().first.startsWith("POST /registration/start?client=android HTTP/1.1"))
            assertTrue(client.xLoginUrl(id).endsWith("/x/login?registration_id=$id"))
        }
    }

    @Test fun authenticationNeedsMatchingSessionAndConfirmedUser() {
        updateServer(200, """{"registration_id":"test-session-123456","status":"x_authenticated","x_authenticated":true,"user":{"id":"42","username":"sample","name":"例","description":"音楽"}}""") { client, received ->
            assertEquals("sample", client.xStatus("test-session-123456").user!!.username)
            assertTrue(received().first.startsWith("GET /registration/test-session-123456/status HTTP/1.1"))
        }
        updateServer(200, """{"registration_id":"another-session-123456","status":"x_authenticated","x_authenticated":true}""") { client, received ->
            assertThrows(IllegalStateException::class.java) { client.xStatus("test-session-123456") }; received()
        }
        updateServer(200, """{"registration_id":"test-session-123456","status":"x_authenticated","x_authenticated":false}""") { client, received ->
            assertThrows(IllegalStateException::class.java) { client.xStatus("test-session-123456") }; received()
        }
    }

    @Test fun postImportStartsOnceAndPollsWithGet() {
        updateServer(200, """{"status":"pending","message":"受付済み"}""") { client, received ->
            assertEquals("pending", client.xImport("test-session-123456", start = true).status)
            assertTrue(received().first.startsWith("POST /registration/test-session-123456/import HTTP/1.1"))
        }
        updateServer(200, """{"status":"ready","fetched_count":20,"analyzed_count":18,"registered_count":3,"source":"demo"}""") { client, received ->
            val result = client.xImport("test-session-123456")
            assertEquals(20, result.fetchedCount)
            assertEquals(18, result.analyzedCount)
            assertEquals(3, result.registeredCount)
            assertTrue(result.isDemo)
            assertTrue(received().first.startsWith("GET /registration/test-session-123456/import HTTP/1.1"))
        }
        updateServer(200, """{"status":"unknown"}""") { client, received ->
            assertThrows(IllegalStateException::class.java) { client.xImport("test-session-123456") }; received()
        }
    }
}
