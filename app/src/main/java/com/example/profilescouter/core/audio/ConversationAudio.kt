/*
 * AAC/M4A録音の末尾を、最後に相手を認識できた時点で切り詰める。
 * 再エンコードせず、送信に必要な圧縮済み音声サンプルだけを新しいM4Aへコピーする。
 */
package com.example.profilescouter.core.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal fun trimConversationAudio(file: File, durationMs: Long) {
    require(durationMs > 0)
    val output = File.createTempFile("conversation-trim-", ".m4a", file.parentFile)
    val extractor = MediaExtractor()
    try {
        try {
            extractor.setDataSource(file.path)
            val sourceTrack = (0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
            extractor.selectTrack(sourceTrack)
            val firstTime = extractor.sampleTime
            // AACの先頭には負のPTSがあり得る。-1だけがサンプル終端を表す。
            check(firstTime != -1L) { "録音に音声データがありません" }
            val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val track = muxer.addTrack(extractor.getTrackFormat(sourceTrack))
                muxer.start()
                val buffer = ByteBuffer.allocate(65_536)
                val info = MediaCodec.BufferInfo()
                val endUs = durationMs * 1000
                var samples = 0
                while (extractor.sampleTime != -1L) {
                    val timeUs = extractor.sampleTime - firstTime
                    if (timeUs >= endUs) break
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) break
                    val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, size, timeUs, flags)
                    muxer.writeSampleData(track, buffer, info)
                    samples++
                    extractor.advance()
                }
                check(samples > 0) { "送信対象の音声がありません" }
                info.set(0, 0, endUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                muxer.writeSampleData(track, buffer, info)
                muxer.stop()
            } finally { muxer.release() }
        } finally { extractor.release() }
        Files.move(output.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally {
        output.delete()
    }
}
