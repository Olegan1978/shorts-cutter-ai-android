package com.shortscutter.app

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@UnstableApi
class DownloadedClipsRenderer(private val context: Context) {
    fun render(paths: List<String>, output: File, width: Int = 720, height: Int = 1280) {
        require(paths.isNotEmpty()) { "Не выбраны видеосцены" }
        val items = paths.map { path ->
            val file = File(path)
            require(file.exists() && file.length() > 1024L) { "Не найден загруженный видеофрагмент" }
            val presentation = Presentation.createForWidthAndHeight(
                width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
                .setEffects(Effects(emptyList(), listOf(presentation)))
                .build()
        }
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(items).build()).build()
        val mainHandler = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        val failure = AtomicReference<Exception?>(null)
        val transformerRef = AtomicReference<Transformer?>(null)

        // Media3 Transformer is application-thread confined: build, start and cancel it on main.
        mainHandler.post {
            try {
                val transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        latch.countDown()
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        failure.set(Exception(exportException.message ?: "Не удалось собрать видео", exportException))
                        latch.countDown()
                    }
                }).build()
                transformerRef.set(transformer)
                transformer.start(composition, output.absolutePath)
            } catch (e: Exception) {
                failure.set(e)
                latch.countDown()
            }
        }

        if (!latch.await(10, TimeUnit.MINUTES)) {
            mainHandler.post { transformerRef.get()?.cancel() }
            throw IllegalStateException("Сборка видео заняла слишком много времени")
        }
        failure.get()?.let { throw it }
        require(output.exists() && output.length() > 1024L) { "Видеофайл не создан" }
    }
}
