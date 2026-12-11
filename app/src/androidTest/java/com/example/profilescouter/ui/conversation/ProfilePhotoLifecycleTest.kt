/*
 * 単色の仮写真を使い、人物写真の読込・再読込・画面切替でrecycled bitmapクラッシュが再発しないか実機で検証する。
 * 実際の顔写真・プロフィール・DB・ネットワークは使用しない。
 */
package com.example.profilescouter.ui.conversation

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.profilescouter.ui.registration.RegistrationPhotoPreview
import com.example.profilescouter.ui.theme.ProfileScouterTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

@OptIn(ExperimentalTestApi::class)
class ProfilePhotoLifecycleTest {
    @get:Rule val compose = createComposeRule()
    private val files = mutableListOf<File>()

    private fun photo(color: Int): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("photo-lifecycle-test-", ".jpg", context.cacheDir)
        val image = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(color)
            file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        } finally { image.recycle() } // このBitmapはUIへ渡していない。
        files += file
        return file
    }

    @After fun cleanUp() { files.forEach { it.delete() } }

    private fun assertPhotoDraws(description: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithContentDescription(description, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        val frame = compose.onNodeWithContentDescription(description, useUnmergedTree = true).captureToImage()
        assertTrue(frame.width > 0 && frame.height > 0)
    }

    @Test fun personPhotoSurvivesReloadAndLeavingScreen() {
        val photo = photo(Color.BLUE)
        val revision = mutableIntStateOf(0)
        val visible = mutableStateOf(true)
        compose.setContent {
            ProfileScouterTheme {
                if (visible.value) PersonTile("テスト", photo.path, revision.intValue, Modifier.size(144.dp), onClick = {})
            }
        }
        repeat(10) {
            assertPhotoDraws("テストの顔写真")
            compose.runOnIdle { revision.intValue++ }
            compose.waitForIdle()
            assertPhotoDraws("テストの顔写真")
            compose.runOnIdle { visible.value = false }
            compose.waitForIdle()
            compose.runOnIdle { visible.value = true }
        }
        assertPhotoDraws("テストの顔写真")
    }

    @Test fun registrationPreviewSurvivesReplacingPhoto() {
        val first = photo(Color.BLUE)
        val second = photo(Color.GREEN)
        val path = mutableStateOf(first.path)
        compose.setContent { ProfileScouterTheme { RegistrationPhotoPreview(path.value, "テスト") } }
        repeat(10) {
            assertPhotoDraws("テスト の撮影画像")
            compose.runOnIdle { path.value = if (path.value == first.path) second.path else first.path }
            compose.waitForIdle()
        }
        assertPhotoDraws("テスト の撮影画像")
    }
}
