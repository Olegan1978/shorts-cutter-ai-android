package com.shortscutter.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Bundle
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Offline Russian narration, encoded to AAC and muxed into the rendered MP4. */
class NativeSpeechNarrator(private val context: Context) {
    private data class AacSample(val bytes: ByteArray, val ptsUs: Long, val flags: Int)

    fun addRussianVoice(video: File, narration: String) {
        val wav = File(context.cacheDir, "narration_" + System.currentTimeMillis() + ".wav")
        val muxed = File(context.cacheDir, "voiced_" + System.currentTimeMillis() + ".mp4")
        try {
            synthesizeOfflineRussian(narration, wav)
            val pcm = readPcmWav(wav)
            val encoded = encodeAac(pcm.data, pcm.sampleRate, pcm.channels)
            mux(video, muxed, encoded.first, encoded.second)
            if (!video.delete()) error("Не удалось заменить исходное видео озвученной версией")
            if (!muxed.renameTo(video)) {
                muxed.copyTo(video, overwrite = true)
                muxed.delete()
            }
        } finally {
            wav.delete()
            muxed.delete()
        }
    }

    private fun synthesizeOfflineRussian(text: String, output: File) {
        val ready = CountDownLatch(1)
        var initStatus = TextToSpeech.ERROR
        val ttsEngine = TextToSpeech(context.applicationContext) { status ->
            initStatus = status
            ready.countDown()
        }
        if (!ready.await(25, TimeUnit.SECONDS) || initStatus != TextToSpeech.SUCCESS) {
            ttsEngine.shutdown()
            error("Не удалось запустить системную озвучку Android")
        }
        val tts = ttsEngine
        try {
            val voice = tts.voices?.filter {
                it.locale.language == "ru" && !it.isNetworkConnectionRequired
            }?.sortedBy { it.name }?.firstOrNull()
                ?: error("На телефоне нет русского офлайн-голоса. Установи русский голос в настройках «Преобразование текста в речь» Android.")
            tts.voice = voice
            tts.language = Locale("ru", "RU")
            tts.setSpeechRate(0.96f)
            tts.setPitch(1.0f)
            val done = CountDownLatch(1)
            var failure: String? = null
            val id = "studio_narration"
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { if (utteranceId == id) done.countDown() }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    failure = "Системный голос не смог озвучить текст"
                    if (utteranceId == id) done.countDown()
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    failure = "Ошибка системной озвучки: " + errorCode
                    if (utteranceId == id) done.countDown()
                }
            })
            val result = tts.synthesizeToFile(text, Bundle(), output, id)
            if (result != TextToSpeech.SUCCESS) error("Не удалось подготовить русскую озвучку")
            if (!done.await(100, TimeUnit.SECONDS)) error("Озвучка заняла слишком много времени")
            failure?.let { error(it) }
            if (!output.exists() || output.length() < 48) error("Системный голос не создал аудиофайл")
        } finally {
            tts.shutdown()
        }
    }

    private data class Pcm(val data: ByteArray, val sampleRate: Int, val channels: Int)

    private fun readPcmWav(file: File): Pcm {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.readInt() != 0x52494646) error("Формат аудио голоса не поддерживается (ожидался WAV)")
            raf.skipBytes(4)
            if (raf.readInt() != 0x57415645) error("Некорректный WAV от системного голоса")
            var sampleRate = 0
            var channels = 0
            var bits = 0
            var dataOffset = -1L
            var dataSize = 0
            while (raf.filePointer + 8 <= raf.length()) {
                val idBytes = ByteArray(4)
                raf.readFully(idBytes)
                val id = String(idBytes, Charsets.US_ASCII)
                val size = Integer.reverseBytes(raf.readInt()).toLong() and 0xffffffffL
                val next = raf.filePointer + size + (size and 1L)
                when (id) {
                    "fmt " -> {
                        val format = raf.readUnsignedByte() or (raf.readUnsignedByte() shl 8)
                        channels = raf.readUnsignedByte() or (raf.readUnsignedByte() shl 8)
                        sampleRate = Integer.reverseBytes(raf.readInt())
                        raf.skipBytes(6)
                        bits = raf.readUnsignedByte() or (raf.readUnsignedByte() shl 8)
                        if (format != 1) error("Русский голос создал не PCM WAV")
                    }
                    "data" -> { dataOffset = raf.filePointer; dataSize = minOf(size, raf.length() - dataOffset).toInt(); break }
                }
                if (next > raf.length()) break
                raf.seek(next)
            }
            if (dataOffset < 0 || sampleRate <= 0 || channels !in 1..2 || bits != 16 || dataSize <= 0) {
                error("Формат WAV голоса не поддерживается")
            }
            val data = ByteArray(dataSize)
            raf.seek(dataOffset)
            raf.readFully(data)
            return Pcm(data, sampleRate, channels)
        }
    }

    private fun encodeAac(pcm: ByteArray, sampleRate: Int, channels: Int): Pair<MediaFormat, List<AacSample>> {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val samples = ArrayList<AacSample>()
        var outputFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            var offset = 0
            var inputEnded = false
            var outputEnded = false
            while (!outputEnded) {
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(10000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)!!
                        input.clear()
                        if (offset >= pcm.size) {
                            codec.queueInputBuffer(inputIndex, 0, 0, pcm.size.toLong() * 1000000L / (sampleRate * channels * 2L), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            val count = minOf(input.remaining(), pcm.size - offset)
                            val aligned = count - count % (channels * 2)
                            input.put(pcm, offset, aligned)
                            val pts = offset.toLong() * 1000000L / (sampleRate * channels * 2L)
                            codec.queueInputBuffer(inputIndex, 0, aligned, pts, 0)
                            offset += aligned
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(info, 10000)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = codec.outputFormat
                    outputIndex >= 0 -> {
                        val buffer = codec.getOutputBuffer(outputIndex)
                        if (info.size > 0 && buffer != null && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            val copy = ByteArray(info.size)
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            buffer.get(copy)
                            samples.add(AacSample(copy, info.presentationTimeUs, info.flags))
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputEnded = true
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        return Pair(outputFormat ?: error("AAC-кодек не выдал формат аудио"), samples)
    }

    private fun mux(video: File, output: File, audioFormat: MediaFormat, audioSamples: List<AacSample>) {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(video.absolutePath)
            var videoTrack = -1
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    videoTrack = i
                    break
                }
            }
            if (videoTrack < 0) error("В готовом ролике не найдена видеодорожка")
            extractor.selectTrack(videoTrack)
            val videoFormat = extractor.getTrackFormat(videoTrack)
            val videoDurationUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) videoFormat.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE
            val outVideo = muxer.addTrack(videoFormat)
            val outAudio = muxer.addTrack(audioFormat)
            muxer.start()
            val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                muxer.writeSampleData(outVideo, buffer, info)
                extractor.advance()
            }
            audioSamples.filter { it.ptsUs < videoDurationUs }.forEach { sample ->
                val audioBuffer = ByteBuffer.wrap(sample.bytes)
                info.offset = 0
                info.size = sample.bytes.size
                info.presentationTimeUs = sample.ptsUs
                info.flags = sample.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME
                muxer.writeSampleData(outAudio, audioBuffer, info)
            }
        } finally {
            runCatching { muxer.stop() }
            muxer.release()
            extractor.release()
        }
    }
}