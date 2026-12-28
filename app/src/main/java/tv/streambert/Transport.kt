package tv.streambert

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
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

// Limit decoder churn on remotes that deliver dozens of repeats per second.
// Each accepted key seeks immediately, so releasing a key never leaves a pending seek.
internal class LiveScrubber {
    private var lastSeek = -1L
    private var direction = false

    fun step(position: Int, duration: Int, forward: Boolean, repeats: Int, now: Long): Int? {
        if (duration <= 0) return null
        if (repeats > 0 && forward == direction && lastSeek >= 0 && now - lastSeek < 200) return null
        val target = scrub(position, duration, forward, repeats)
        if (target == position) return null
        direction = forward
        lastSeek = now
        return target
    }

    fun acceptSample(requestTime: Long) = lastSeek < 0 || requestTime - lastSeek >= 350
}

internal enum class Tool {
    SPEED, PREVIOUS, PLAY, NEXT, CC, SETTINGS, TIME, LANGUAGE, AUDIO, STREAM;

    fun vertical(up: Boolean) = when {
        up -> TIME
        this == TIME -> PLAY
        else -> this
    }

    fun horizontal(right: Boolean, previous: Boolean, next: Boolean): Tool {
        if (this == TIME) return TIME
        val row = listOfNotNull(SPEED, PREVIOUS.takeIf { previous }, PLAY, NEXT.takeIf { next }, CC, SETTINGS)
        return row[(row.indexOf(this) + if (right) 1 else -1).coerceIn(0, row.lastIndex)]
    }
}

@Composable
internal fun LoadingStatus(message: String) {
    val motion = rememberInfiniteTransition(label = "Loading")
    val angle by motion.animateFloat(0f,360f,infiniteRepeatable(tween(1000,easing=LinearEasing)),label="Spinner")
    Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.size(18.dp)) {
            drawArc(Accent,angle,260f,false,style=androidx.compose.ui.graphics.drawscope.Stroke(
                width=2.5.dp.toPx(),cap=StrokeCap.Round))
        }
        Copy(message,15)
    }
}

@Composable
private fun Control(focused: Boolean, name: String, diameter: Int = 44, content: @Composable (Color) -> Unit) {
    val ink = if (focused) Ink else Color.White
    Box(Modifier.size(diameter.dp).semantics { contentDescription = name; selected = focused }
        .background(if (focused) Color.White else Ink.copy(.52f),CircleShape), contentAlignment = Alignment.Center) {
        content(ink)
    }
}

@Composable
private fun PlaySymbol(ink: Color, paused: Boolean, skip: Boolean = false, backward: Boolean = false) {
    Canvas(Modifier.size(if (skip) 21.dp else 29.dp).graphicsLayer { scaleX = if (backward) -1f else 1f }) {
        val w = size.width
        if (!paused && !skip) {
            for (x in listOf(.21f, .59f)) drawRoundRect(ink, Offset(w*x, w*.12f),
                Size(w*.2f, w*.76f), CornerRadius(w*.04f))
        } else {
            val x = if (skip) .03f else .24f
            drawPath(Path().apply {
                moveTo(w*x, w*.09f); lineTo(w*(x+.66f), w*.5f); lineTo(w*x, w*.91f); close()
            }, ink)
            if (skip) drawRect(ink, Offset(w*.8f, w*.09f), Size(w*.13f,w*.82f))
        }
    }
}

@Composable
internal fun Transport(movie: Film, position: Int, duration: Int, paused: Boolean, speed: Double,
                       selected: Tool, previous: Boolean, next: Boolean, captions: Boolean) {
    val time = position
    val fraction = (time.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    val episode = movie.episode
    val meta = if (episode != null) "S${episode.season}:E${episode.number}  ·  ${episode.title}"
        else listOfNotNull(movie.year.takeIf { it.isNotBlank() }, duration.takeIf { it > 0 }?.let {
            (if (it >= 3600) "${it/3600}h " else "") + "${it/60%60}m"
        }).joinToString("  •  ")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent,
        .39f to Color.Transparent, .55f to Color.Black.copy(.24f), 1f to Color.Black.copy(.95f)))) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = ScreenInset).padding(bottom = 26.dp)) {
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
                Box(Modifier.fillMaxWidth(fraction).height(height).background(Accent, CircleShape))
                Box(Modifier.offset(x = (width-knob)*fraction).size(knob).background(Color.White, CircleShape))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Label(clock(time), 15, false)
                Label(if (duration > 0) "−" + clock(duration-time) else "--:--", 15, false)
            }
            Spacer(Modifier.height(9.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    Control(selected == Tool.SPEED, "Playback speed", 51) { Copy("${speed}×",15,it,weight=FontWeight.Bold) }
                }
                Row(Modifier,
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(50.dp)) {
                        if (previous) Control(selected == Tool.PREVIOUS, "Previous episode", 50) { PlaySymbol(it,true,true,true) }
                    }
                    Control(selected == Tool.PLAY, if (paused) "Play" else "Pause", 52) { PlaySymbol(it,paused) }
                    Box(Modifier.size(50.dp)) {
                        if (next) Control(selected == Tool.NEXT, "Next episode", 50) { PlaySymbol(it,true,true) }
                    }
                }
                Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                    Control(selected == Tool.CC, "Subtitles") { ink ->
                        Text("CC", Modifier.border(1.7.dp, ink, RoundedCornerShape(4.dp))
                            .background(if (captions) ink else Color.Transparent, RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (captions) (if (selected == Tool.CC) Color.White else Ink) else ink)
                    }
                    Control(selected == Tool.SETTINGS, "Settings") {
                        Icon(Icons.Default.Settings, null, Modifier.size(26.dp), tint = it)
                    }
                }
            }
        }
    }
}

internal fun playerMenuScroll(offset: Int, height: Int, start: Int, end: Int): Int = when {
    offset < start || height >= end - start -> offset - start
    offset + height > end -> offset + height - end
    else -> 0
}

@Composable
internal fun Options(title: String, items: List<String>, cursor: Int, checked: Int = -1, notice: String = "") {
    val state = rememberLazyListState()
    LaunchedEffect(cursor, items.size) {
        if (cursor !in items.indices) return@LaunchedEffect
        // A changing status message can resize the menu without moving the cursor.
        snapshotFlow {
            val info = state.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == cursor }
            when {
                info.viewportSize.height == 0 -> 0
                row == null -> null
                else -> playerMenuScroll(row.offset, row.size, info.viewportStartOffset, info.viewportEndOffset)
            }
        }.collect { delta ->
            if (delta == null) state.scrollToItem(cursor)
            else if (delta != 0) state.scrollBy(delta.toFloat())
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.25f)).padding(30.dp), contentAlignment = Alignment.CenterEnd) {
        Column(Modifier.width(310.dp).tvPanel().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label(title, 23)
            if (notice.isNotBlank()) Copy(notice,14,Muted,4)
            LazyColumn(Modifier.weight(1f, fill = false), state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(items.size) { i ->
                    MenuRow(items[i], i == cursor, checked = i == checked)
                }
            }
        }
    }
}
