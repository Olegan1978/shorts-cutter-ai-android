package com.shortscutter.app.engine

import java.util.UUID

/**
 * Platform-independent project description for the AI Video Engine.
 * Heavyweight video-generation models are optional backends, not a phone requirement.
 */
data class VideoProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val languageTag: String = "ru-RU",
    val aspectRatio: AspectRatio = AspectRatio.VERTICAL_9_16,
    val resolution: VideoResolution = VideoResolution.P720,
    val fps: Int = 30,
    val characters: List<CharacterProfile> = emptyList(),
    val scenes: List<VideoScene> = emptyList(),
    val createdAtEpochMs: Long = System.currentTimeMillis()
) {
    fun validate(requireScenes: Boolean = true): List<String> = buildList {
        if (title.isBlank()) add("Название проекта не задано")
        if (fps !in 24..60) add("Частота кадров должна быть от 24 до 60")
        if (requireScenes && scenes.isEmpty()) add("Добавьте хотя бы одну сцену")
        characters.forEachIndexed { index, character ->
            if (character.name.isBlank()) add("Персонаж ${index + 1}: укажите имя")
            if (character.visualDescription.isBlank()) add("Персонаж ${index + 1}: добавьте внешность")
        }
        val characterIds = characters.map { it.id }.toSet()
        scenes.forEachIndexed { index, scene ->
            if (scene.durationMs <= 0L) add("Сцена ${index + 1}: длительность должна быть больше нуля")
            if (scene.description.isBlank()) add("Сцена ${index + 1}: добавьте описание")
            scene.characterIds.filterNot { it in characterIds }.forEach {
                add("Сцена ${index + 1}: персонаж не найден в проекте")
            }
        }
    }
}

enum class AspectRatio(val width: Int, val height: Int) {
    VERTICAL_9_16(9, 16),
    LANDSCAPE_16_9(16, 9),
    SQUARE_1_1(1, 1)
}

enum class VideoResolution(val shortEdge: Int) { P480(480), P720(720), P1080(1080) }

data class CharacterProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val visualDescription: String,
    val referenceImageUri: String? = null,
    val voiceId: String? = null
)

data class VideoScene(
    val id: String = UUID.randomUUID().toString(),
    val order: Int,
    val description: String,
    val durationMs: Long = 4_000L,
    val shot: ShotType = ShotType.MEDIUM,
    val cameraMotion: CameraMotion = CameraMotion.STATIC,
    val characterIds: List<String> = emptyList(),
    val dialogue: List<DialogueLine> = emptyList(),
    val visualAssetUri: String? = null,
    val generatedVideoUri: String? = null
)

enum class ShotType { WIDE, MEDIUM, CLOSE_UP, EXTREME_CLOSE_UP }
enum class CameraMotion { STATIC, SLOW_PUSH_IN, PULL_OUT, PAN_LEFT, PAN_RIGHT, HANDHELD }

data class DialogueLine(
    val id: String = UUID.randomUUID().toString(),
    val characterId: String? = null,
    val text: String,
    val emotion: VoiceEmotion = VoiceEmotion.NEUTRAL,
    val startOffsetMs: Long = 0L
)

enum class VoiceEmotion { NEUTRAL, HAPPY, SAD, ANGRY, WHISPER, EXCITED }

/** A backend can run on-device today or on a user's desktop GPU later. */
interface EngineBackend {
    val id: String
    val displayName: String
    fun isAvailable(): Boolean
}
