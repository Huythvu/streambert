package tv.streambert

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

internal val subtitleLanguages = linkedMapOf("en" to "English", "sv" to "Swedish",
    "vi" to "Vietnamese", "da" to "Danish", "no" to "Norwegian", "fi" to "Finnish", "de" to "German",
    "es" to "Spanish", "fr" to "French", "it" to "Italian", "pt" to "Portuguese", "ja" to "Japanese",
    "ko" to "Korean", "zh" to "Chinese")

@Composable
internal fun TvSettings(autoplay: Boolean, toggleAutoplay: () -> Unit, account: () -> Unit, rows: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val playback = remember { context.personal("playback") }
    val captions = remember { context.personal("player_settings") }
    val profiles = remember { context.getSharedPreferences("profiles", 0) }
    val profile = profiles.getString("name." + profiles.getString("active", "main"), "Home")
    var chooser by remember { mutableStateOf(profiles.getBoolean("chooser", false)) }
    var priority by remember { mutableStateOf(playback.getString("priority", "last")) }
    var language by remember { mutableStateOf(captions.getString("captions", null)) }
    var audio by remember { mutableStateOf(captions.getString("audio", null)) }
    var style by remember { mutableStateOf(CaptionStyle.read(captions)) }
    var page by remember { mutableIntStateOf(0) }
    var focus by remember { mutableIntStateOf(0) }
    val languages = linkedMapOf<String?,String>(null to "Player default", "off" to "Off") + subtitleLanguages
    val audioChoices = linkedMapOf<String?,String>(null to "Player default") + subtitleLanguages +
        (audio?.takeUnless { it in subtitleLanguages }?.let { mapOf(it to it) } ?: emptyMap())
    val sources = mapOf("last" to "Last working") + MovieProvider.entries.associate { it.name to it.label }
    fun state(on: Boolean) = if (on) "On" else "Off"
    key(page) {
        when (page) {
            7 -> Choices("Preferred audio", audioChoices.values.toList(), { page = 0 },
                audioChoices.keys.indexOf(audio), "Vidrift uses this language when available. Picking an audio track updates this profile.") {
                audio = audioChoices.keys.elementAt(it)
                captions.edit().putString("audio", audio).apply()
                page = 0
            }
            2 -> Choices("Try first in Auto", sources.values.toList(), { page = 0 },
                sources.keys.indexOf(priority), "Last working remembers each movie or series. Auto still tries the other sources. Manual selection overrides this.") {
                priority = sources.keys.elementAt(it)
                playback.edit().putString("priority", priority).apply()
                page = 0
            }
            3 -> Choices("Preferred subtitles", languages.values.toList(), { page = 0 },
                languages.keys.indexOf(language), "Applies when the player offers this language. A choice in CC updates this preference.") {
                language = languages.keys.elementAt(it)
                captions.edit().putString("captions", language).apply()
                page = 0
            }
            4 -> Choices("Subtitle appearance", listOf("Size   ${style.size}", "Color   ${style.ink.label}",
                "Background   ${style.box.label}", "Restore defaults"), { page = 0 },
                note = "Applies to imported files and supported video captions. Some players draw their own subtitles.") {
                style = when (it) {
                    0 -> style.nextSize()
                    1 -> style.nextColor()
                    2 -> style.nextBox()
                    else -> CaptionStyle()
                }
                style.save(captions)
            }
            else -> Choices("Settings   ·   $profile", listOf(
                "TMDB connection and updates",
                "Play next episode   " + state(autoplay),
                "Auto priority   " + (sources[priority] ?: "Last working"),
                "Subtitles   " + (languages[language] ?: language),
                "Subtitle appearance",
                "Ask who’s watching   " + state(chooser), "Customize Home rows",
                "Audio   " + audioChoices[audio]
            ), close, focus, "Playback preferences apply to this profile. The startup prompt applies to everyone on this TV.") {
                focus = it
                when (it) {
                    0 -> { close(); account() }
                    1 -> toggleAutoplay()
                    2, 3, 4, 7 -> page = it
                    6 -> rows()
                    5 -> {
                        chooser = !chooser
                        profiles.edit().putBoolean("chooser", chooser).apply()
                    }
                }
            }
        }
    }
}
