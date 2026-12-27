package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon

internal val Ink = Color(0xff09090b)
internal val Panel = Color(0xff151518)
internal val SurfaceTone = Color(0xff232327)
internal val SelectedTone = Color(0xff48212c)
internal val Muted = Color(0xffbec3ce)
internal val Reading = Color(0xffe0e1e6)
internal val Accent = Color(0xffff374e)
internal val ScreenInset = 36.dp
internal val TileShape = RoundedCornerShape(8.dp)
internal val PanelShape = RoundedCornerShape(16.dp)

internal fun Modifier.tvPanel(alpha: Float = 1f) = background(Panel.copy(alpha), PanelShape)
    .border(1.dp, Color.White.copy(.08f), PanelShape)

// Draw both edges inside the tile, so bright posters and clipped grid edges
// stay readable. Focus changes don't resize the tile or its neighbours.
@Composable
internal fun MediaTile(modifier: Modifier, open: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(modifier.clip(TileShape).background(SurfaceTone)
        .onFocusChanged { focused = it.isFocused }.clickable(onClick = open)) {
        content()
        if (focused) Box(Modifier.matchParentSize()
            .border(2.5.dp,Color.White,TileShape)
            .border(4.5.dp,Ink.copy(.9f),TileShape))
    }
}

// Both D-pad focus in dialogs and the player's key-driven cursor use this row.
@Composable
internal fun MenuRow(label: String, focused: Boolean, modifier: Modifier = Modifier,
                     checked: Boolean = false, forward: Boolean = false, value: String? = null) {
    val ink = if (focused) Ink else Color.White
    Row(modifier.fillMaxWidth().background(if (focused) Color.White else SurfaceTone,TileShape)
        .heightIn(min = 40.dp).padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Copy(label,15,ink,lines=2,weight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
        if (value != null) Copy(value,14,if (focused) Ink else Muted,lines=2,
            modifier=Modifier.widthIn(max=140.dp))
        if (checked) Icon(Icons.Default.Check,null,Modifier.size(18.dp),tint=if (focused) Ink else Accent)
        else if (forward) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,Modifier.size(18.dp),
            tint=if (focused) Ink else Muted)
    }
}
