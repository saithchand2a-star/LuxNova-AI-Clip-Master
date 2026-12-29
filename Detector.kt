package com.luxnova.clipmaster

import android.content.Context
import android.media.*
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlinx.coroutines.*

data class Clip(val startSec: Int, val lengthSec: Int, val score: Float)

/** Finds action by sudden loudness: gunfire, explosions, crashes, shouting. */
object Detector {
    /** Returns one loudness (RMS) value per second of audio. */
    suspend fun loudness(context: Context, uri: Uri, progress: (Float) -> Unit): FloatArray =
        withContext(Dispatchers.Default) {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(context, uri, null)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
                } ?: error("This video has no audio. Record with game sound on.")
                val format = extractor.getTrackFormat(track)
                extractor.selectTrack(track)
                val seconds = (format.getLong(MediaFormat.KEY_DURATION) / 1_000_000).toInt() + 1
                val sum = DoubleArray(seconds)
                val count = LongArray(seconds)
                val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec = decoder
                decoder.configure(format, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var shown = -1
                while (true) {
                    ensureActive()
                    if (!inputDone) {
                        val i = decoder.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val size = extractor.readSampleData(decoder.getInputBuffer(i)!!, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = decoder.dequeueOutputBuffer(info, 10_000)
                    if (o >= 0) {
                        val buffer = decoder.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val pcm = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val s = (info.presentationTimeUs / 1_000_000).toInt().coerceIn(0, seconds - 1)
                        while (pcm.hasRemaining()) {
                            val v = pcm.get() / 32768.0
                            sum[s] += v * v
                            count[s]++
                        }
                        decoder.releaseOutputBuffer(o, false)
                        if (s != shown) { shown = s; progress(s.toFloat() / seconds) }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
                FloatArray(seconds) { if (count[it] > 0) sqrt(sum[it] / count[it]).toFloat() else 0f }
            } finally {
                codec?.release()
                extractor.release()
            }
        }

    /** Picks non-overlapping windows around peaks that stand out from the last/next 30 s. */
    fun pick(levels: FloatArray, length: Int, maxClips: Int = 8): List<Clip> {
        val n = levels.size
        fun avg(from: Int, to: Int): Float {
            val a = from.coerceAtLeast(0)
            val b = to.coerceAtMost(n)
            var total = 0f
            for (i in a until b) total += levels[i]
            return total / (b - a).coerceAtLeast(1)
        }
        val score = FloatArray(n) { avg(it - 1, it + 2) * 2 - avg(it - 30, it + 30) }
        val len = length.coerceAtMost(n)
        val clips = mutableListOf<Clip>()
        for (peak in score.indices.sortedByDescending { score[it] }) {
            if (clips.size == maxClips || score[peak] <= 0f) break
            // 60% build-up before the peak, 40% payoff after it
            val start = (peak - len * 6 / 10).coerceIn(0, n - len)
            if (clips.none { start < it.startSec + it.lengthSec && it.startSec < start + len })
                clips += Clip(start, len, score[peak])
        }
        return clips
    }
}
