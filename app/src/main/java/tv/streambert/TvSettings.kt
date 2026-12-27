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
    var autoBackups by remember { mutableStateOf(playback.getBoolean(MovieProvider.AUTO_BACKUPS, false)) }
    var language by remember { mutableStateOf(captions.getString("captions", null)) }
    var audio by remember { mutableStateOf(captions.getString("audio", null)) }
    var style by remember { mutableStateOf(CaptionStyle.read(captions)) }
    var page by remember { mutableIntStateOf(0) }
    var focus by remember { mutableIntStateOf(0) }
    val languages = linkedMapOf<String?,String>(null to "Player default", "off" to "Off") + subtitleLanguages
    val audioChoices = linkedMapOf<String?,String>(null to "Player default") + subtitleLanguages +
        (audio?.takeUnless { it in subtitleLanguages }?.let { mapOf(it to it) } ?: emptyMap())
    fun state(on: Boolean) = if (on) "On" else "Off"
    key(page) {
        when (page) {
            7 -> Choices("Preferred audio", audioChoices.values.toList(), { page = 0 },
                audioChoices.keys.indexOf(audio), "Vidrift uses this language when available. Picking an audio track updates this profile.") {
                audio = audioChoices.keys.elementAt(it)
                captions.edit().putString("audio", audio).apply()
                page = 0
            }
            2 -> Choices("Backup sources", listOf("Manual only", "Automatic after Vidrift fails"), { page = 0 },
                if (autoBackups) 1 else 0, "Vidfast, Vidnest and Aether may show ads you cannot close with a remote. You can always choose a backup in Playback source.") {
                autoBackups = it == 1
                playback.edit().putBoolean(MovieProvider.AUTO_BACKUPS, autoBackups).apply()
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
                "Play next episode", "Backup sources", "Subtitles", "Subtitle appearance",
                "Ask who’s watching", "Customize Home rows", "Audio"
            ), close, focus, "Playback preferences apply to this profile. The startup prompt applies to everyone on this TV.",
                values = mapOf(1 to state(autoplay), 2 to if (autoBackups) "Automatic" else "Manual only",
                    3 to (languages[language] ?: language), 5 to state(chooser), 7 to audioChoices[audio])) {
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
