package tv.streambert

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.tv.material3.Icon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.Text

internal fun scrub(position: Int, duration: Int, forward: Boolean, repeats: Int): Int {
    val step = when {
        repeats >= 18 -> 120
        repeats >= 6 -> 60
        else -> 15
    }
    return (position + if (forward) step else -step).coerceIn(0, (duration - 1).coerceAtLeast(0))
}

internal enum class Tool {
    PREVIOUS, PLAY, NEXT, TIME, REWIND, FORWARD, SPEED, CC, SETTINGS;

    fun vertical(up: Boolean) = when (this) {
        PREVIOUS, PLAY, NEXT -> if (up) this else TIME
        TIME -> if (up) PLAY else REWIND
        else -> if (up) TIME else this
    }

    fun horizontal(right: Boolean, previous: Boolean, next: Boolean): Tool {
        val row = when (this) {
            PREVIOUS, PLAY, NEXT -> listOfNotNull(PREVIOUS.takeIf { previous }, PLAY, NEXT.takeIf { next })
            TIME -> return TIME
            else -> listOf(REWIND, FORWARD, SPEED, CC, SETTINGS)
        }
        return row[(row.indexOf(this) + if (right) 1 else -1).coerceIn(0, row.lastIndex)]
    }
}

@Composable
private fun Control(focused: Boolean, name: String, diameter: Int = 44, content: @Composable () -> Unit) {
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "Control focus")
    Box(Modifier.size(diameter.dp).scale(scale).semantics { contentDescription = name; selected = focused }
        .then(if (focused) Modifier.background(Color.White.copy(.18f), CircleShape)
            .border(1.7.dp, Color.White, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun PlaySymbol(paused: Boolean, skip: Boolean = false, backward: Boolean = false) {
    Canvas(Modifier.size(if (skip) 21.dp else 29.dp).graphicsLayer { scaleX = if (backward) -1f else 1f }) {
        val w = size.width
        if (!paused && !skip) {
            for (x in listOf(.21f, .59f)) drawRoundRect(Color.White, Offset(w*x, w*.12f),
                Size(w*.2f, w*.76f), CornerRadius(w*.04f))
        } else {
            val x = if (skip) .03f else .24f
            drawPath(Path().apply {
                moveTo(w*x, w*.09f); lineTo(w*(x+.66f), w*.5f); lineTo(w*x, w*.91f); close()
            }, Color.White)
            if (skip) drawRect(Color.White, Offset(w*.8f, w*.09f), Size(w*.13f,w*.82f))
        }
    }
}

@Composable
private fun SkipSymbol(forward: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(29.dp).graphicsLayer { scaleX = if (forward) 1f else -1f }) {
            val w = size.width
            val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Color.White,-44f,314f,false,Offset(w*.06f,w*.13f),Size(w*.88f,w*.85f),style=stroke)
            drawPath(Path().apply {
                moveTo(w*.39f,w*.015f); lineTo(w*.52f,w*.13f); lineTo(w*.39f,w*.25f)
            }, Color.White, style=stroke)
        }
        Text("30", Modifier.offset(y = 2.dp), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
    }
}

@Composable
internal fun Transport(movie: Film, position: Int, duration: Int, paused: Boolean, speed: Double,
                       selected: Tool, preview: Int?, previous: Boolean, next: Boolean, captions: Boolean) {
    val time = preview ?: position
    val fraction = (time.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val episode = movie.episode
    val meta = if (episode != null) "S${episode.season}:E${episode.number}  ·  ${episode.title}"
        else listOfNotNull(movie.year.takeIf { it.isNotBlank() }, duration.takeIf { it > 0 }?.let {
            (if (it >= 3600) "${it/3600}h " else "") + "${it/60%60}m"
        }).joinToString("  •  ")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(.19f),
        .39f to Color.Black.copy(.09f), .55f to Color.Black.copy(.24f), 1f to Color.Black.copy(.95f)))) {
        Row(Modifier.align(Alignment.Center).offset(y = (-19).dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            Box(Modifier.size(50.dp)) {
                if (previous) Control(selected == Tool.PREVIOUS, "Previous episode", 50) { PlaySymbol(true,true,true) }
            }
            Control(selected == Tool.PLAY, if (paused) "Play" else "Pause", 66) { PlaySymbol(paused) }
            Box(Modifier.size(50.dp)) {
                if (next) Control(selected == Tool.NEXT, "Next episode", 50) { PlaySymbol(true,true) }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 44.dp).padding(bottom = 26.dp)) {
            Text(movie.name, color = Color.White, fontSize = 33.sp, lineHeight = 38.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(meta, color = Color.White.copy(.75f), fontSize = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.CenterStart) {
                val focused = selected == Tool.TIME
                val width = maxWidth
                val height = if (focused) 6.dp else 4.dp
                val knob = if (focused) 17.dp else 12.dp
                Box(Modifier.fillMaxWidth().height(height).background(Color.White.copy(.4f), CircleShape))
                Box(Modifier.fillMaxWidth(fraction).height(height).background(Red, CircleShape))
                Box(Modifier.offset(x = (width-knob)*fraction).size(knob).background(Color.White, CircleShape))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Label(clock(time), 15, false)
                Label(if (duration > 0) "−" + clock(duration-time) else "--:--", 15, false)
            }
            Spacer(Modifier.height(9.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Control(selected == Tool.REWIND, "Back 30 seconds") { SkipSymbol(false) }
                Control(selected == Tool.FORWARD, "Forward 30 seconds") { SkipSymbol(true) }
                Control(selected == Tool.SPEED, "Playback speed", 51) { Label("${speed}×", 15) }
                Spacer(Modifier.weight(1f))
                Control(selected == Tool.CC, "Subtitles") {
                    Text("CC", Modifier.border(1.7.dp, Color.White, RoundedCornerShape(4.dp))
                        .background(if (captions) Color.White else Color.Transparent, RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (captions) Color.Black else Color.White)
                }
                Control(selected == Tool.SETTINGS, "Settings") {
                    Icon(Icons.Default.Settings, null, Modifier.size(26.dp), tint = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun Options(title: String, items: List<String>, cursor: Int, checked: Int = -1, notice: String = "") {
    val state = rememberLazyListState()
    LaunchedEffect(cursor) {
        if (state.layoutInfo.visibleItemsInfo.none { it.index == cursor } ||
            state.layoutInfo.visibleItemsInfo.lastOrNull()?.index == cursor) state.scrollToItem(cursor)
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.25f)).padding(30.dp), contentAlignment = Alignment.CenterEnd) {
        Column(Modifier.width(310.dp).background(Color(0xf013161c), RoundedCornerShape(18.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(title, 23)
            if (notice.isNotBlank()) Label(notice, 14, false)
            LazyColumn(Modifier.weight(1f, fill = false), state = state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(items.size) { i ->
                    val color = if (i == cursor) Color.Black else Color.White
                    Row(Modifier.fillMaxWidth().background(if (i == cursor) Color.White else Color.Transparent,
                        RoundedCornerShape(9.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(items[i], Modifier.weight(1f), color = color, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (i == checked) Icon(Icons.Default.Check, null, tint = color)
                    }
                }
            }
        }
    }
}
