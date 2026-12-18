/*
 * 登録写真の方向とプロフィール入力の共通ルールを定義する。
 */
package com.example.profilescouter.model

internal enum class FaceDirection(val field: String, val label: String, val guide: String) {
    FRONT("front_image", "正面", "顔を正面に向けて撮影してください"),
    LEFT("left_image", "顔を右に向ける（左側面）", "スマホを正面に置き、自分の右へ顔を向けます。左頬がカメラに見える向きです。"),
    RIGHT("right_image", "顔を左に向ける（右側面）", "スマホを正面に置き、自分の左へ顔を向けます。右頬がカメラに見える向きです。")
}

internal data class XAccount(val id: String, val username: String, val name: String, val description: String)
internal data class XRegistrationStatus(val status: String, val user: XAccount?, val message: String = "")
internal data class XImportStatus(val status: String, val message: String, val fetchedCount: Int,
    val analyzedCount: Int, val registeredCount: Int, val isDemo: Boolean = false)

internal fun validRegistrationSession(value: String): Boolean = value.matches(Regex("[A-Za-z0-9_-]{16,128}"))

internal fun validateRegistration(name: String, department: String, description: String) {
    require(name.trim().isNotEmpty()) { "氏名を入力してください" }
    require(name.length <= 100 && department.length <= 100 && description.length <= 1000) {
        "氏名・所属は100文字、その他の属性は1000文字以内で入力してください"
    }
}
