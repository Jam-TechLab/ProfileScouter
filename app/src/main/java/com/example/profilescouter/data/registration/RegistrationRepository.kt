/*
 * X認証の状態確認、3方向の顔写真・プロフィール登録、登録後の投稿取り込みをPCへ依頼する。
 */
package com.example.profilescouter.data.registration

import com.example.profilescouter.core.network.normalizeServerUrl
import com.example.profilescouter.model.FaceDirection
import com.example.profilescouter.model.validateRegistration
import com.example.profilescouter.model.XAccount
import com.example.profilescouter.model.XRegistrationStatus
import com.example.profilescouter.model.XImportStatus
import com.example.profilescouter.model.validRegistrationSession

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

internal class RegistrationRejected(message: String) : Exception(message)

/** Blocking I/O. One deliberate request, no automatic retries or redirects. */
internal class RegistrationRepository(baseUrl: String) {
    private val base = normalizeServerUrl(baseUrl)

    fun startXRegistration(): String {
        val json = sessionRequest("/registration/start?client=android", "POST")
        val id = json.getString("registration_id")
        check(json.opt("success") == true && validRegistrationSession(id)) { "X連携の開始結果を確認できませんでした" }
        return id
    }

    fun xLoginUrl(id: String): String {
        require(validRegistrationSession(id))
        return "$base/x/login?registration_id=$id"
    }

    fun xStatus(id: String): XRegistrationStatus {
        require(validRegistrationSession(id))
        val json = sessionRequest("/registration/$id/status")
        check(json.getString("registration_id") == id) { "X連携のセッションが一致しません" }
        val status = json.getString("status")
        val user = json.optJSONObject("user")?.let {
            XAccount(it.getString("id"), it.getString("username"), it.optString("name"), it.optString("description"))
        }
        check(status != "x_authenticated" || (json.opt("x_authenticated") == true && user != null)) { "X認証の結果を確認できませんでした" }
        return XRegistrationStatus(status, user, (json.opt("message") as? String).orEmpty())
    }

    fun xImport(id: String, start: Boolean = false): XImportStatus {
        require(validRegistrationSession(id))
        return parseXImportStatus(sessionRequest("/registration/$id/import", if (start) "POST" else "GET"))
    }

    private fun sessionRequest(path: String, method: String = "GET"): JSONObject {
        val connection = URI(base + path).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000; connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (method == "POST") {
                connection.doOutput = true; connection.setFixedLengthStreamingMode(0)
                connection.outputStream.use { }
            }
            val code = connection.responseCode
            val input = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = input?.bufferedReader(Charsets.UTF_8)?.use { it.readTextLimited() }.orEmpty()
            check(code in 200..299) {
                if (code == 400 || code == 404) "連携を確認できません。時間切れの場合はX連携をやり直してください（HTTP $code）"
                else "PCとのX連携でエラーになりました（HTTP $code）"
            }
            return JSONObject(raw)
        } finally { connection.disconnect() }
    }

    /** PC側の更新APIと合わせる仕様。新規登録APIへは送らない。 */
    fun update(personId: Long, name: String, department: String, description: String) {
        require(personId > 0)
        validateRegistration(name, department, description)
        val body = JSONObject().put("name", name.trim()).put("department", department.trim())
            .put("description", description.trim()).toString().toByteArray(Charsets.UTF_8)
        val connection = URI("$base/persons/$personId/profile").toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "PUT"
            connection.connectTimeout = 5000; connection.readTimeout = 15000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val input = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = input?.bufferedReader(Charsets.UTF_8)?.use { it.readTextLimited() }.orEmpty()
            check(code in 200..299) { if (code == 404 || code == 405) "PC側のプロフィール更新APIが未対応、または人物が存在しません"
                else "プロフィールを更新できませんでした（HTTP $code）" }
            val json = JSONObject(response)
            check(json.opt("updated") == true && json.getLong("person_id") == personId) { "プロフィールの更新結果を確認できませんでした" }
        } finally { connection.disconnect() }
    }

    fun register(name: String, department: String, description: String,
        photos: Map<FaceDirection, ByteArray>, registrationId: String? = null): Long {
        require(registrationId == null || validRegistrationSession(registrationId)) { "Xの認証情報を確認できません" }
        validateRegistration(name, department, description)
        require(FaceDirection.entries.all { photos[it]?.isNotEmpty() == true }) { "3方向の写真を撮影してください" }
        val boundary = "ScouterRegistration-${UUID.randomUUID()}"
        val parts = registrationParts(boundary, name, department, description, photos, registrationId)
        val length = parts.sumOf { it.size.toLong() }
        require(length <= 15L * 1024 * 1024) { "写真の合計が15MBを超えています。撮り直してください" }
        val connection = URI("$base/register").toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 5000
            connection.readTimeout = 60000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(length)
            connection.outputStream.use { output -> parts.forEach { output.write(it) } }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readTextLimited() }.orEmpty()
            return parseRegistrationResponse(code, connection.contentType.orEmpty(), response)
        } finally { connection.disconnect() }
    }
}

internal fun parseXImportStatus(json: JSONObject): XImportStatus {
    val status = json.getString("status")
    check(status in setOf("pending", "fetching", "analyzing", "ready", "unavailable", "error")) {
        "投稿の取り込み状態を確認できませんでした"
    }
    return XImportStatus(status, (json.opt("message") as? String).orEmpty(),
        json.optInt("fetched_count", 0), json.optInt("analyzed_count", 0), json.optInt("registered_count", 0),
        json.optString("source") == "demo")
}

private fun java.io.Reader.readTextLimited(): String {
    val buffer = CharArray(65537)
    var size = 0
    while (size < buffer.size) {
        val count = read(buffer, size, buffer.size - size)
        if (count < 0) break
        size += count
    }
    check(size <= 65536) { "登録結果が大きすぎます。PC側で登録状況を確認してください" }
    return String(buffer, 0, size)
}

internal fun registrationParts(boundary: String, name: String, department: String,
    description: String, photos: Map<FaceDirection, ByteArray>, registrationId: String?): List<ByteArray> = buildList {
    fun text(value: String) = value.toByteArray(Charsets.UTF_8)
    val fields = linkedMapOf("name" to name.trim(), "affiliation" to department.trim(), "bio" to description.trim())
    if (registrationId != null) fields["registration_id"] = registrationId
    fields
        .forEach { (field, value) ->
            add(text("--$boundary\r\nContent-Disposition: form-data; name=\"$field\"\r\n\r\n$value\r\n"))
        }
    FaceDirection.entries.forEach { direction ->
        add(text("--$boundary\r\nContent-Disposition: form-data; name=\"${direction.field}\"; filename=\"${direction.name.lowercase()}.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n"))
        add(requireNotNull(photos[direction]))
        add(text("\r\n"))
    }
    add(text("--$boundary--\r\n"))
}

internal fun parseRegistrationResponse(code: Int, contentType: String, response: String): Long {
    val mediaType = contentType.substringBefore(';').trim().lowercase()
    check(mediaType == "application/json" || mediaType.endsWith("+json")) {
        "PCがJSON以外を返しました（HTTP $code）。登録APIのJSON対応と、PC側の登録状況を確認してください"
    }
    val json = try { JSONObject(response) } catch (_: Exception) {
        throw IllegalStateException("登録結果のJSONを読み取れません。PC側で登録状況を確認してください")
    }
    if (code !in 200..299 || json.opt("success") != true) {
        val message = when (code) {
            413 -> "写真のサイズが大きすぎます。撮り直してください"
            else -> ((json.opt("message") as? String) ?: (json.opt("detail") as? String))?.takeIf { it.isNotBlank() }?.take(300)
                ?: "登録できませんでした（HTTP $code）"
        }
        if (code in 400..499 || (code in 200..299 && json.opt("success") == false))
            throw RegistrationRejected(message)
        throw IllegalStateException(message)
    }
    val id = json.opt("person_id")
    check((id is Int || id is Long) && (id as Number).toLong() > 0) {
        "登録IDを確認できません。再送せず、PC側で登録状況を確認してください"
    }
    return (id as Number).toLong()
}
