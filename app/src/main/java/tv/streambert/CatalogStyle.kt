package tv.streambert

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.tv.material3.*
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import coil.compose.rememberAsyncImagePainter
import coil.compose.AsyncImagePainter
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import kotlinx.coroutines.*

@Composable
internal fun Copy(text: String, size: Int = 14, color: Color = Color.White, lines: Int = 1,
                  weight: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = size.sp, lineHeight = (size + 5).sp, color = color, maxLines = lines,
        fontWeight = weight, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Kicker(text: String) {
    Text(text.uppercase(), fontSize = 11.sp, letterSpacing = 1.7.sp, color = Accent,
        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun Chip(name: String, modifier: Modifier = Modifier, active: Boolean = false,
                  flat: Boolean = false, size: Int = 14, pill: Boolean = false, click: () -> Unit) {
    var focus by remember { mutableStateOf(false) }
    val shape = if (pill) RoundedCornerShape(50) else TileShape
    Box(modifier.height(if (pill) 30.dp else 34.dp).onFocusChanged { focus = it.isFocused }
        .background(when { focus -> Color.White; flat -> Color.Transparent
            active -> SelectedTone; pill -> Color.White.copy(.12f); else -> SurfaceTone },shape)
        .then(if (pill) Modifier.border(1.dp,Color.White.copy(.18f),shape) else Modifier)
        .clip(shape).clickable(onClick = click)
        .padding(horizontal = if (name.length <= 1) 3.dp else 10.dp), contentAlignment = Alignment.Center) {
        Copy(name, size, when { focus -> Ink; active || pill -> Color.White; else -> Muted },
            weight = if (active || focus) FontWeight.Bold else FontWeight.Medium)
        if (active) Box(Modifier.align(Alignment.BottomCenter).height(3.dp).width(23.dp)
            .background(Accent,RoundedCornerShape(2.dp)))
    }
}

@Composable
internal fun Masthead(nav: CatalogNav, anchor: FocusRequester, entry: FocusRequester?, profile: () -> Unit, settings: () -> Unit) {
    Row(Modifier.focusProperties { if (entry != null) down = entry }
        .fillMaxWidth().height(56.dp).background(Brush.verticalGradient(listOf(Ink.copy(.86f),Ink.copy(.60f))))
        .padding(horizontal = ScreenInset),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Canvas(Modifier.size(18.dp,22.dp)) {
            val w = size.width
            for (i in 0..2) drawLine(Accent,Offset(w*(.1f+i*.29f),size.height*(.66f+i*.12f)),
                Offset(w*(.31f+i*.29f),size.height*(.10f+i*.12f)),w*.17f,StrokeCap.Round)
        }
        Text("STREAMBERT", color = Accent, fontWeight = FontWeight.Black, fontSize = 18.sp, letterSpacing = (-.45).sp)
        Spacer(Modifier.width(20.dp))
        Destination.entries.forEach { tab ->
            val active = tab == nav.tab
            Chip(tab.label, if (active) Modifier.focusRequester(anchor) else Modifier, active, true, 15) {
                nav.navigate(tab)
            }
        }
        Spacer(Modifier.weight(1f))
        val ctx = LocalContext.current
        val prefs = ctx.getSharedPreferences("profiles",0)
        val name = prefs.getString("name." + prefs.getString("active","main"),"Home") ?: "Home"
        Action("Settings",Icons.Default.Settings,compact=true,click=settings)
        Action("Profiles",Icons.Default.Person,compact=true,click=profile)
        if (name != "Home") Copy(name.take(12),13,Muted)
    }
}

@Composable
internal fun Skeleton(fraction: Float, height: Int) {
    Box(Modifier.fillMaxWidth(fraction).height(height.dp).background(SurfaceTone,RoundedCornerShape(7.dp)))
}

@Composable
internal fun PosterSkeletons(columns: Int) {
    Column(Modifier.padding(7.dp),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        repeat(2) {
            Row(horizontalArrangement=Arrangement.spacedBy(11.dp)) {
                repeat(columns) {
                    Box(Modifier.weight(1f).aspectRatio(.68f).background(SurfaceTone,RoundedCornerShape(8.dp)))
                }
            }
        }
    }
}

@Composable
internal fun TitleMark(api: Tmdb, film: Film, height: Int, size: Int) = key(film.catalogKey) {
    var logo by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(api) {
        delay(440)
        try {
            logo = withContext(Dispatchers.IO) { api.logo(film) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
        }
    }
    Box(Modifier.fillMaxWidth().height(height.dp),contentAlignment=Alignment.CenterStart) {
        val fallback: @Composable () -> Unit = { Copy(film.name,size,lines=2,weight=FontWeight.Black) }
        if (logo == null) fallback()
        else SubcomposeAsyncImage(logo,film.name,Modifier.widthIn(max=340.dp).fillMaxHeight(),
            alignment=Alignment.CenterStart,contentScale=ContentScale.Fit,
            loading={ fallback() },error={ fallback() })
    }
}

@Composable
internal fun ArtBackdrop(film: Film, modifier: Modifier = Modifier, home: Boolean = false) {
    var url by remember { mutableStateOf(film.image(true)) }
    // Let repeated D-pad presses settle before decoding another large backdrop.
    LaunchedEffect(film.catalogKey) { delay(420); url = film.image(true) }
    Box(modifier.background(Ink)) {
        // Keep the previous image until Coil decodes the next one.
        val context = LocalContext.current
        val painter = rememberAsyncImagePainter(remember(url) {
            val width = (context.resources.displayMetrics.widthPixels * .92f).toInt().coerceIn(640,1280)
            coil.request.ImageRequest.Builder(context).data(url).size(width,width*9/16).build()
        })
        var artwork by remember { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }
        LaunchedEffect(painter.state) {
            when (val state = painter.state) {
                is AsyncImagePainter.State.Success -> artwork = state.painter
                is AsyncImagePainter.State.Error -> artwork = null
                else -> Unit
            }
        }
        Crossfade(artwork,Modifier.fillMaxHeight().fillMaxWidth(.92f).align(Alignment.CenterEnd),
            animationSpec=tween(150),label="Backdrop") { image ->
            if (image != null) Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,
                alignment=if (home) Alignment.TopCenter else Alignment.Center)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Ink,.11f to Ink,.40f to Ink.copy(.78f),.62f to Ink.copy(.38f),1f to Ink.copy(.08f)))
            .background(if (home) Brush.verticalGradient(0f to Ink.copy(.32f),.20f to Color.Transparent,
                .51f to Ink.copy(.12f),.84f to Ink,1f to Ink)
                else Brush.verticalGradient(0f to Ink.copy(.4f),.36f to Color.Transparent,
                    .64f to Ink.copy(.18f),1f to Ink.copy(.94f))))
    }
}

@Composable
internal fun ScoreLabel(film: Film) {
    val rating = catalogRating(film) ?: return
    Row(Modifier.background(Ink.copy(.7f),RoundedCornerShape(5.dp))
        .border(1.dp,rating.color.copy(.45f),RoundedCornerShape(5.dp))
        .padding(horizontal=5.dp,vertical=2.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        Copy(rating.source.label,11,Ink,weight=FontWeight.Black,modifier=Modifier
            .background(rating.color,RoundedCornerShape(3.dp)).padding(horizontal=4.dp))
        Copy(rating.label.substringAfter(' '),14,weight=FontWeight.Bold)
    }
}

private val Rating.color get() = when (source) {
    RatingSource.IMDB -> Color(0xffffcf40)
    RatingSource.ANILIST -> Color(0xff75ceff)
    RatingSource.TMDB -> Color(0xff74e5cc)
}

@Composable
internal fun Metadata(film: Film) {
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (film.year.isNotBlank()) Copy(film.year,14,Muted)
        Copy(film.episode?.code ?: if (film.series) "TV series" else "Movie",13,Color.White,
            modifier = Modifier.background(Color.White.copy(.13f),RoundedCornerShape(4.dp)).padding(horizontal=7.dp,vertical=2.dp))
        ScoreLabel(film)
        film.episode?.runtime?.takeIf { it > 0 }?.let { Copy("$it min",13,Muted) }
    }
}

@Composable
internal fun Poster(item: CatalogItem, modifier: Modifier, progress: WatchProgress? = null,
                    watched: Boolean = false, wide: Boolean = false, focus: () -> Unit, open: () -> Unit) {
    val film = (item as? CatalogItem.Title)?.film
    MediaTile(modifier.onFocusChanged { if (it.isFocused) focus() },open) {
        Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) {
            val url = if (wide) film?.image(true) else item.image
            if (!wide && film != null) Copy(item.name,14,lines=3,modifier=Modifier.padding(8.dp))
            val context = LocalContext.current
            val artwork = remember(context,url,wide) {
                val width = (context.resources.displayMetrics.widthPixels / if (wide) 4 else 6)
                    .coerceIn(120,if (wide) 640 else 342)
                coil.request.ImageRequest.Builder(context).data(url)
                    .size(width,if (wide) width*9/16 else width*3/2).build()
            }
            AsyncImage(artwork,item.name,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
            if (wide || item is CatalogItem.Person) {
                Column(Modifier.fillMaxSize().background(Brush.verticalGradient(.25f to Color.Transparent,1f to Color.Black.copy(.94f)))
                    .padding(11.dp),verticalArrangement=Arrangement.Bottom) {
                    Copy(item.name,15,lines=2,weight=FontWeight.Bold)
                    if (progress == null && wide && film?.episode != null) Copy("Up next   ·   " + film.episode.code,12,Muted)
                    if (progress != null) Copy(listOfNotNull(film?.episode?.code,"${progress.remainingMinutes} min left").joinToString("   ·   "),12,Muted)
                    if (item is CatalogItem.Person) Copy(item.role,12,Muted)
                }
            } else if (film != null) {
                val badge = when {
                    film.episode != null -> (if (watched) "✓ " else "") + film.episode.code
                    watched -> "✓ Watched"
                    else -> ""
                }
                if (badge.isNotEmpty()) Copy(badge,11,Color.White,
                    weight=FontWeight.Bold,modifier=Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Ink.copy(.88f),RoundedCornerShape(4.dp)).padding(horizontal=5.dp,vertical=2.dp))
            }
            if (progress != null) Box(Modifier.align(Alignment.BottomCenter)) { Progress(progress.fraction) }
        }
    }
}
