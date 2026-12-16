package com.stanaudio.core.model

import kotlinx.serialization.json.Json

/** Reads and writes `project.json`. Unknown keys are ignored so newer files still open. */
object ProjectJson {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(project: Project): String = json.encodeToString(Project.serializer(), project)

    fun decode(text: String): Project = json.decodeFromString(Project.serializer(), text)
}
