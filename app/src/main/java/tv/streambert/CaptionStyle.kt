package tv.streambert

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

internal enum class CaptionInk(val label: String, val hex: String) {
    WHITE("White", "#FFFFFF"), YELLOW("Yellow", "#FFE270"), CYAN("Cyan", "#92EBFF")
}

internal enum class CaptionBox(val label: String, val alpha: Float) {
    SOFT("Dim", .76f), SOLID("Black", 1f), CLEAR("None", 0f)
}

internal data class CaptionStyle(
    val size: Int = 23,
    val ink: CaptionInk = CaptionInk.WHITE,
    val box: CaptionBox = CaptionBox.SOFT
) {
    fun nextSize() = copy(size = when (size) { 18 -> 23; 23 -> 28; 28 -> 33; else -> 18 })
    fun nextColor() = copy(ink = CaptionInk.entries[(ink.ordinal+1) % CaptionInk.entries.size])
    fun nextBox() = copy(box = CaptionBox.entries[(box.ordinal+1) % CaptionBox.entries.size])

    fun save(prefs: SharedPreferences) {
        prefs.edit().putInt("size",size).putString("ink",ink.name).putString("box",box.name).apply()
    }

    // Vidrift's own overlay moves when its hidden controls wake up after a seek.
    // Pin it to the same viewport inset as imported subtitles, without changing cue visibility.
    fun cueScript(): String {
        val css = "font-size:${size.coerceIn(18,33)*100/540.0}vh !important;" +
            "color:${ink.hex} !important;background-color:rgba(0,0,0,${box.alpha}) !important;" +
            "text-shadow:0 1px 3px black !important;"
        return """
        let style=document.getElementById('streambert-cues');
        if(!style){
          style=document.createElement('style');
          style.id='streambert-cues';
          document.head.appendChild(style);
        }
        style.textContent='video::cue {$css}';
        if(location.hostname==='embed.vidrift.net'){
          style.textContent+='html body .caption-overlay {$css bottom:7.78vh !important;top:auto !important;transition:none !important;line-height:1.2 !important;padding:.7vh 1.8vh !important;border-radius:.9vh !important;max-width:85vw !important;box-sizing:border-box !important;}';
        }
        """.trimIndent()
    }

    companion object {
        fun read(prefs: SharedPreferences) = CaptionStyle(
            prefs.getInt("size",23).coerceIn(18,33),
            CaptionInk.entries.firstOrNull { it.name == prefs.getString("ink",null) } ?: CaptionInk.WHITE,
            CaptionBox.entries.firstOrNull { it.name == prefs.getString("box",null) } ?: CaptionBox.SOFT
        )
    }
}

@Composable
internal fun SubtitleLine(line: String, style: CaptionStyle, modifier: Modifier = Modifier) {
    Text(line, modifier.widthIn(max = 780.dp)
        .background(Color.Black.copy(style.box.alpha), RoundedCornerShape(5.dp))
        .padding(horizontal = 10.dp, vertical = 4.dp),
        style = TextStyle(color = Color(android.graphics.Color.parseColor(style.ink.hex)),
            textAlign = TextAlign.Center, fontSize = style.size.sp, lineHeight = (style.size + 5).sp,
            shadow = Shadow(Color.Black, Offset(0f,2f),4f)))
}
