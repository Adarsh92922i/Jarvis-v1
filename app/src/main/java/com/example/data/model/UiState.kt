package com.example.data.model

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class OrbState(val label: String, val telemetryCode: String) {
    IDLE("STANDBY", "SYS.NOMINAL"),
    LISTENING("LISTENING", "AUDIO.CAPTURE"),
    THINKING("PROCESSING", "NEURAL.SYNC"),
    SPEAKING("VOCALIZING", "TTS.ACTIVE"),
    ERROR("ALERT", "DIAG.FAULT")
}

enum class JarvisTab(val title: String) {
    HOME("Home"),
    CHAT("Chat"),
    TOOLS("Tools"),
    HISTORY("History"),
    SETTINGS("Settings")
}

enum class LanguageMode(val displayName: String, val localeTag: String) {
    ENGLISH("English", "en-IN"),
    HINDI("Hindi", "hi-IN"),
    HINGLISH("Hinglish", "en-IN");

    companion object {
        fun fromString(raw: String?): LanguageMode =
            entries.firstOrNull { it.displayName.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: ENGLISH
    }
}

enum class AiModelMode(val id: String, val label: String, val description: String) {
    BALANCED("balanced", "Balanced (Hydrogen)", "Gemini 4 Hydrogen — smart reasoning & fast streaming"),
    FAST("fast", "Ultra-Fast (Flash-Lite)", "Gemini 3.5 Flash-Lite — instant budget-optimized responses"),
    DEEP("deep", "Deep Analysis (Hydrogen+)", "Gemini 4 Hydrogen Medium Thinking — complex problem solving");

    companion object {
        fun fromId(raw: String?): AiModelMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: BALANCED
    }
}

enum class ImageArtStyle(val label: String, val promptSuffix: String) {
    REALISTIC("Realistic", "photorealistic, ultra detailed, natural lighting, 8k DSLR clarity"),
    CINEMATIC("Cinematic", "cinematic film still, dramatic atmospheric lighting, anamorphic lens, rich color grading"),
    ANIME("Anime", "high-detail modern anime key visual, vibrant cel shading, expressive lighting"),
    FANTASY("Fantasy", "epic high-fantasy concept art, intricate magical atmosphere, painterly detail"),
    FUTURISTIC("Futuristic", "sleek sci-fi cyberpunk hologram aesthetic, glowing cyan and electric blue accents, high-tech")
}
