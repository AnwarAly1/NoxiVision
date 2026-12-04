package com.noxideus.visionclaude.core.model

/**
 * A vision mode (iOS `VisionMode`). Phase 2 uses General only; Phase 5 adds the
 * other built-in modes, the picker and custom modes.
 */
data class VisionMode(
    val id: String,
    val name: String,
    /** SF Symbol name, stored as on iOS and mapped to a Material Symbol in the UI (PARITY I6). */
    val icon: String,
    /** `#RRGGBB`. */
    val color: String,
    val systemPrompt: String,
    val quickActions: List<String>,
    val isBuiltIn: Boolean,
)

object BuiltInModes {
    /** Copied verbatim from iOS `VisionMode.general` (Models/VisionMode.swift:30-38). */
    val General = VisionMode(
        id = "general",
        name = "General",
        icon = "eye.fill",
        color = "#E87B35",
        systemPrompt = "You are a versatile vision assistant. Describe what you see in the image clearly and " +
            "concisely. Answer questions about objects, text, scenes, and context visible in the frame. Provide " +
            "helpful observations and actionable information based on the visual input.",
        quickActions = listOf("What do you see?", "Read the text", "Describe this scene", "What is this?"),
        isBuiltIn = true,
    )
}

/**
 * The text sent to Claude for [userText] in this mode (PROTOCOL.md §1.3, iOS
 * SessionViewModel.swift:340). The format is exact, including the two newlines.
 */
fun VisionMode.wireText(userText: String): String = "[Mode: $name] $systemPrompt\n\nUser: $userText"
