package com.bth0mp.fieldkit.mobile

internal const val PROJECT_LIMIT = 500

// Project identity matches history filtering: exact, trimmed, case-sensitive names.
internal class ProjectRules(saved: Map<String, *> = emptyMap<String, String>()) {
    val entries = buildMap<String, String> {
        saved.forEach { (name, value) ->
            if (valid(name) && value is String && value.isNotBlank() && value.length <= PROJECT_LIMIT) {
                put(name, value.trim())
            }
        }
    }

    private fun valid(name: String) = name.length in 1..40 && name == name.trim()

    fun choices(projects: List<String>) = (projects.filter(::valid) + entries.keys).distinct()

    fun edit(project: String, text: String): ProjectRules {
        require(valid(project) && text.length <= PROJECT_LIMIT)
        return ProjectRules(if (text.isBlank()) entries - project else entries + (project to text.trim()))
    }

    fun resolve(defaults: ReplyOptions, project: String): ReplyOptions =
        entries[project]?.let { defaults.copy(instructions = it) } ?: defaults
}
