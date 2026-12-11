/*
 * 合成した4秒の無音M4Aを使い、末尾の音声サンプルと再生時間が実際に切り詰められることを実機で確認する。
 */
package com.example.profilescouter.core.audio

import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConversationAudioTest {
    private fun durationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            return retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        } finally { retriever.release() }
    }

    @Test fun removesTrailingSamplesAndUpdatesM4aDuration() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File.createTempFile("audio-trim-test-", ".m4a", instrumentation.targetContext.cacheDir)
        try {
            instrumentation.context.assets.open("silence-4s.m4a").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            assertTrue(durationMs(file) >= 3900)
            trimConversationAudio(file, 1250)
            assertTrue("Trimmed duration: ${durationMs(file)}", durationMs(file) in 1225L..1275L)
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.path)
                extractor.selectTrack(0)
                val firstTime = extractor.sampleTime
                assertTrue(firstTime != -1L)
                var samples = 0
                while (extractor.sampleTime != -1L) {
                    assertTrue("Sample after cutoff: ${extractor.sampleTime}", extractor.sampleTime - firstTime < 1_250_000)
                    samples++
                    extractor.advance()
                }
                assertTrue(samples > 0)
            } finally { extractor.release() }
        } finally { file.delete() }
    }
}
