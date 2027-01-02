package com.example.explorerpro.ui

import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import java.io.RandomAccessFile

/** Matroska reading that can still skip when the file has no index, by finding clusters itself. */
@androidx.annotation.OptIn(UnstableApi::class)
class ClusterSeekExtractor(private val path: String, private val inner: Extractor) : Extractor by inner {
    override fun init(output: ExtractorOutput) {
        inner.init(object : ExtractorOutput by output {
            override fun seekMap(seekMap: SeekMap) {
                output.seekMap(if (seekMap.isSeekable) seekMap else ClusterSeekMap(path, seekMap.durationUs))
            }
        })
    }

    companion object {
        fun factory(path: String, flags: Int) = ExtractorsFactory {
            arrayOf<Extractor>(ClusterSeekExtractor(path, MatroskaExtractor(DefaultSubtitleParserFactory(), flags)))
        }
    }
}

/** Halves the file until it lands on the cluster just before the wanted time. */
@androidx.annotation.OptIn(UnstableApi::class)
private class ClusterSeekMap(private val path: String, private val total: Long) : SeekMap {
    override fun isSeekable(): Boolean = true
    override fun getDurationUs(): Long = total

    override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints =
        SeekMap.SeekPoints(runCatching { find(timeUs) }.getOrNull() ?: SeekPoint(0L, 0L))

    private fun find(target: Long): SeekPoint? = RandomAccessFile(path, "r").use { file ->
        val scale = scale(file)
        var best = next(file, 0L, scale)
        var low = best?.position ?: 0L
        var high = file.length()
        while (best != null && high - low > 262_144L) {
            val middle = (low + high) / 2
            val found = next(file, middle, scale)
            if (found != null && found.position < high && found.timeUs <= target) {
                best = found
                low = found.position + 4
            } else {
                high = middle
            }
        }
        best
    }

    private fun next(file: RandomAccessFile, from: Long, scale: Long): SeekPoint? {
        val chunk = ByteArray(65536)
        var at = from
        val end = minOf(file.length(), from + 24L * 1024 * 1024)
        while (at < end - 4) {
            file.seek(at)
            val n = file.read(chunk)
            if (n < 5) break
            for (i in 0..n - 4) {
                if (chunk[i] == 0x1F.toByte() && chunk[i + 1] == 0x43.toByte() &&
                    chunk[i + 2] == 0xB6.toByte() && chunk[i + 3] == 0x75.toByte()
                ) {
                    val time = time(file, at + i + 4)
                    if (time != null) return SeekPoint(time * scale / 1000, at + i)
                }
            }
            at += n - 3
        }
        return null
    }

    /** The timestamp that opens a cluster, or null when these bytes were not really one. */
    private fun time(file: RandomAccessFile, at: Long): Long? {
        file.seek(at)
        val head = ByteArray(32)
        if (file.read(head) < 24) return null
        val first = head[0].toInt() and 0xFF
        if (first == 0) return null
        var i = Integer.numberOfLeadingZeros(first) - 23
        if (head[i] == 0xBF.toByte()) i += 6
        if (head[i] != 0xE7.toByte()) return null
        val length = (head[i + 1].toInt() and 0xFF) - 0x80
        if (length !in 1..8) return null
        return number(head, i + 2, length)
    }

    private fun scale(file: RandomAccessFile): Long {
        val head = ByteArray(65536)
        file.seek(0)
        val n = file.read(head)
        for (i in 0..n - 16) {
            if (head[i] == 0x2A.toByte() && head[i + 1] == 0xD7.toByte() && head[i + 2] == 0xB1.toByte()) {
                val length = (head[i + 3].toInt() and 0xFF) - 0x80
                if (length in 1..8) return number(head, i + 4, length)
            }
        }
        return 1_000_000L
    }

    private fun number(bytes: ByteArray, from: Int, length: Int): Long {
        var value = 0L
        for (k in 0 until length) value = (value shl 8) or (bytes[from + k].toLong() and 0xFF)
        return value
    }
}
