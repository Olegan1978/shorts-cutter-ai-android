package com.shortscutter.app.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Offline JSON storage for editable projects and character profiles. */
class EngineProjectStore(context: Context) {
    private val directory = File(context.filesDir, "video_engine_projects").apply { mkdirs() }

    fun save(project: VideoProject) {
        val errors = project.validate(requireScenes = false)
        require(errors.isEmpty()) { errors.joinToString("; ") }
        val file = File(directory, "${project.id}.json")
        val temporary = File(directory, "${project.id}.json.tmp")
        val backup = File(directory, "${project.id}.json.bak")
        temporary.writeText(encode(project).toString(2), Charsets.UTF_8)
        if (backup.exists()) backup.delete()
        if (file.exists() && !file.renameTo(backup)) {
            temporary.delete()
            error("Не удалось подготовить замену файла проекта")
        }
        if (!temporary.renameTo(file)) {
            if (backup.exists()) backup.renameTo(file)
            temporary.delete()
            error("Не удалось сохранить проект")
        }
        backup.delete()
    }

    fun load(projectId: String): VideoProject? {
        val file = File(directory, "${projectId}.json")
        if (!file.isFile) return null
        return decode(JSONObject(file.readText(Charsets.UTF_8)))
    }

    fun list(): List<ProjectSummary> = directory.listFiles()
        ?.filter { it.isFile && it.extension == "json" }
        ?.mapNotNull { file ->
            runCatching {
                val json = JSONObject(file.readText(Charsets.UTF_8))
                ProjectSummary(
                    id = json.getString("id"),
                    title = json.optString("title", "Без названия"),
                    sceneCount = json.optJSONArray("scenes")?.length() ?: 0,
                    createdAtEpochMs = json.optLong("createdAtEpochMs", 0L)
                )
            }.getOrNull()
        }
        ?.sortedByDescending { it.createdAtEpochMs }
        ?: emptyList()

    fun delete(projectId: String): Boolean =
        File(directory, "${projectId}.json").let { !it.exists() || it.delete() }

    private fun encode(project: VideoProject): JSONObject {
        val characters = JSONArray()
        project.characters.forEach { character ->
            characters.put(JSONObject()
                .put("id", character.id)
                .put("name", character.name)
                .put("visualDescription", character.visualDescription)
                .put("referenceImageUri", character.referenceImageUri)
                .put("voiceId", character.voiceId))
        }
        val scenes = JSONArray()
        project.scenes.forEach { scene ->
            val dialogue = JSONArray()
            scene.dialogue.forEach { line ->
                dialogue.put(JSONObject()
                    .put("id", line.id)
                    .put("characterId", line.characterId)
                    .put("text", line.text)
                    .put("emotion", line.emotion.name)
                    .put("startOffsetMs", line.startOffsetMs))
            }
            scenes.put(JSONObject()
                .put("id", scene.id)
                .put("order", scene.order)
                .put("description", scene.description)
                .put("durationMs", scene.durationMs)
                .put("shot", scene.shot.name)
                .put("cameraMotion", scene.cameraMotion.name)
                .put("characterIds", JSONArray(scene.characterIds))
                .put("dialogue", dialogue)
                .put("visualAssetUri", scene.visualAssetUri)
                .put("generatedVideoUri", scene.generatedVideoUri))
        }
        return JSONObject()
            .put("id", project.id)
            .put("title", project.title)
            .put("languageTag", project.languageTag)
            .put("aspectRatio", project.aspectRatio.name)
            .put("resolution", project.resolution.name)
            .put("fps", project.fps)
            .put("createdAtEpochMs", project.createdAtEpochMs)
            .put("characters", characters)
            .put("scenes", scenes)
    }

    private fun decode(json: JSONObject): VideoProject {
        val characterJson = json.optJSONArray("characters") ?: JSONArray()
        val characters = (0 until characterJson.length()).map { index ->
            val item = characterJson.getJSONObject(index)
            CharacterProfile(
                id = item.optString("id"),
                name = item.optString("name"),
                visualDescription = item.optString("visualDescription"),
                referenceImageUri = item.optString("referenceImageUri").takeUnless { it.isBlank() || it == "null" },
                voiceId = item.optString("voiceId").takeUnless { it.isBlank() || it == "null" }
            )
        }
        val scenesJson = json.optJSONArray("scenes") ?: JSONArray()
        val scenes = (0 until scenesJson.length()).map { index ->
            val item = scenesJson.getJSONObject(index)
            val linesJson = item.optJSONArray("dialogue") ?: JSONArray()
            val lines = (0 until linesJson.length()).map { lineIndex ->
                val line = linesJson.getJSONObject(lineIndex)
                DialogueLine(
                    id = line.optString("id"),
                    characterId = line.optString("characterId").takeUnless { it.isBlank() || it == "null" },
                    text = line.optString("text"),
                    emotion = enumValue(line.optString("emotion"), VoiceEmotion.NEUTRAL),
                    startOffsetMs = line.optLong("startOffsetMs", 0L)
                )
            }
            val idsJson = item.optJSONArray("characterIds") ?: JSONArray()
            VideoScene(
                id = item.optString("id"),
                order = item.optInt("order", index),
                description = item.optString("description"),
                durationMs = item.optLong("durationMs", 4_000L),
                shot = enumValue(item.optString("shot"), ShotType.MEDIUM),
                cameraMotion = enumValue(item.optString("cameraMotion"), CameraMotion.STATIC),
                characterIds = (0 until idsJson.length()).map { idsJson.optString(it) },
                dialogue = lines,
                visualAssetUri = item.optString("visualAssetUri").takeUnless { it.isBlank() || it == "null" },
                generatedVideoUri = item.optString("generatedVideoUri").takeUnless { it.isBlank() || it == "null" }
            )
        }
        return VideoProject(
            id = json.optString("id"),
            title = json.optString("title"),
            languageTag = json.optString("languageTag", "ru-RU"),
            aspectRatio = enumValue(json.optString("aspectRatio"), AspectRatio.VERTICAL_9_16),
            resolution = enumValue(json.optString("resolution"), VideoResolution.P720),
            fps = json.optInt("fps", 30),
            characters = characters,
            scenes = scenes,
            createdAtEpochMs = json.optLong("createdAtEpochMs", 0L)
        )
    }

    private inline fun <reified T : Enum<T>> enumValue(value: String, fallback: T): T =
        runCatching { enumValueOf<T>(value) }.getOrDefault(fallback)
}

data class ProjectSummary(
    val id: String,
    val title: String,
    val sceneCount: Int,
    val createdAtEpochMs: Long
)
