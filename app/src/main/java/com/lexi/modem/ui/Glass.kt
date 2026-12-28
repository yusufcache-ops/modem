package com.lexi.modem.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lexi.modem.R

/* "Gece camı" tuvalinin renkleri ve ölçüleri */
val Night = Color(0xFF070B12)
val Ink = Color(0xFFF2F6FA)
val Mint = Color(0xFF5FF0CE)
val OnMint = Color(0xFF04130F)
val Amber = Color(0xFFFFC857)
val Coral = Color(0xFFFF8A7A)
fun ink(a: Float) = Ink.copy(alpha = a)
fun white(a: Float) = Color.White.copy(alpha = a)
val Smooth = CubicBezierEasing(.2f, .8f, .2f, 1f)

@OptIn(ExperimentalTextApi::class)
private fun family(res: Int, vararg weights: Int) = FontFamily(weights.map {
    Font(res, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})
private val Inter = family(R.font.inter, 400, 500, 600)
private val Mono = family(R.font.jetbrains_mono, 400, 500)

@Composable
fun Label(
    text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = Ink, weight: Int = 400,
    mono: Boolean = false, spacing: TextUnit = 0.sp, line: TextUnit = TextUnit.Unspecified, lines: Int = 1,
) = BasicText(
    text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color, size, FontWeight(weight), fontFamily = if (mono) Mono else Inter, letterSpacing = spacing, lineHeight = line),
)

@Composable
fun Section(text: String, modifier: Modifier = Modifier) =
    Label(text, 11.sp, modifier.padding(start = 4.dp, top = 6.dp), ink(.62f), 600, spacing = 1.54.sp)

fun fieldStyle(mono: Boolean) = TextStyle(Ink, if (mono) 14.sp else 15.sp, fontFamily = if (mono) Mono else Inter)

/* Simgeler: tuvaldeki SVG yolları, 24 birimlik alan */
object Icons {
    const val MENU = "M4 7h16M4 12h10M4 17h16"
    const val BACK = "M14 6l-6 6 6 6"
    const val NEXT = "M10 6l6 6-6 6"
    const val REFRESH = "M20 12a8 8 0 1 1-2.3-5.7M20 4v4h-4"
    const val GRID = "M6 4h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM15 4h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM6 13h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2zM15 13h3a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-3a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2z"
    const val NET = "M10 5a2 2 0 1 0 4 0a2 2 0 1 0-4 0M3 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0M17 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0M12 7v5M12 12l-6 5M12 12l6 5"
    const val PHONE = "M9.5 3h5a2.5 2.5 0 0 1 2.5 2.5v13a2.5 2.5 0 0 1-2.5 2.5h-5a2.5 2.5 0 0 1-2.5-2.5v-13a2.5 2.5 0 0 1 2.5-2.5zM11 18h2"
    const val GEAR = "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0M12 3v3M12 18v3M3 12h3M18 12h3M5.6 5.6l2.1 2.1M16.3 16.3l2.1 2.1M5.6 18.4l2.1-2.1M16.3 7.7l2.1-2.1"
    const val CHECK = "M5 12.5l4.5 4.5L19 7.5"
    const val ALERT = "M12 4l9 16H3zM12 10v4M12 17h.01"
    const val CUT = "M4 12a8 8 0 1 0 16 0a8 8 0 1 0-16 0M6.4 6.4l11.2 11.2"
}

@Composable
fun Icon(path: String, size: Dp, color: Color = Ink, stroke: Float = 1.7f, modifier: Modifier = Modifier) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Box(modifier.size(size).drawBehind {
        scale(this.size.width / 24f, Offset.Zero) { drawPath(p, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    })
}

/** Arkadaki iki yumuşak ışık. Bulanıklık filtresi yerine geçişli boya: her karede yeniden hesaplanmaz. */
@Composable
fun Backdrop(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize().background(Night).drawBehind {
    fun glow(c: Color, a: Float, x: Float, y: Float, r: Float) = drawRect(Brush.radialGradient(
        0f to c.copy(alpha = a), .35f to c.copy(alpha = a * .86f), .6f to c.copy(alpha = a * .42f), .82f to c.copy(alpha = a * .1f), 1f to c.copy(alpha = 0f),
        center = Offset(x, y), radius = r.dp.toPx()))
    glow(Color(0xFF19C6A8), .45f, size.width - 50.dp.toPx(), 220.dp.toPx(), 270f)
    glow(Color(0xFF2B6BFF), .45f, 30.dp.toPx(), size.height - 210.dp.toPx(), 260f)
})

@Composable
fun Modifier.press(enabled: Boolean = true, label: String? = null, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .97f else 1f, tween(200, easing = Smooth), label = "bas")
    return this.graphicsLayer { scaleX = s; scaleY = s }
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
        .clickable(source, null, enabled, role = role, onClick = onClick)
}

fun Modifier.card(radius: Dp, fill: Float = .07f, edge: Float = .16f): Modifier {
    val shape = RoundedCornerShape(radius)
    return clip(shape).background(white(fill)).border(1.dp, Brush.verticalGradient(0f to white(edge + .12f), .12f to white(edge), 1f to white(edge)), shape)
}

@Composable
fun RoundButton(icon: String, label: String, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).press(label = label, onClick = onClick).clip(CircleShape).background(white(.08f)).border(1.dp, white(.16f), CircleShape),
    contentAlignment = Alignment.Center,
) { Icon(icon, 20.dp) }

@Composable
fun Dot(tone: Color, size: Dp = 7.dp, square: Boolean = false) =
    Box(Modifier.size(size).clip(if (square) RoundedCornerShape(2.dp) else CircleShape).background(tone))

@Composable
fun Toggle(on: Boolean, enabled: Boolean, label: String, onClick: () -> Unit) {
    val track by animateColorAsState(if (on) Mint else white(.18f), tween(260), label = "ray")
    val knob by animateColorAsState(if (on) OnMint else Ink, tween(260), label = "top")
    val x by animateDpAsState(if (on) 25.dp else 3.dp, spring(.75f, Spring.StiffnessMediumLow), label = "yer")
    Box(Modifier.size(56.dp, 44.dp).graphicsLayer { alpha = if (enabled) 1f else .45f }
        .semantics { contentDescription = label }
        .press(enabled, role = Role.Switch, onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(52.dp, 30.dp).clip(CircleShape).background(track)) {
            Box(Modifier.offset { IntOffset(x.roundToPx(), 3.dp.roundToPx()) }.size(24.dp).clip(CircleShape).background(knob))
        }
    }
}

/** Ekrana girerken sırayla yükselen parça. */
@Composable
fun Modifier.enter(order: Int): Modifier {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(500, delayMillis = order.coerceAtMost(4) * 50, easing = Smooth)) }
    return graphicsLayer { alpha = p.value; translationY = (1 - p.value) * 14.dp.toPx() }
}

/** İçeriği bir katmana kaydeder; üstte yüzen camlar bu katmanı bulanık gösterir. */
@Composable
fun GlassSource(layer: GraphicsLayer, content: @Composable BoxScope.() -> Unit) = Box(
    Modifier.fillMaxSize().drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }, content = content,
)

/** Gerçek buzlu cam: arkasındaki içeriği bulanıklaştırır (Android 12+); eskilerde daha koyu yarı saydam zemin. */
@Composable
fun Modifier.frosted(source: GraphicsLayer, shape: Shape, tint: Float = .07f, edge: Float = .16f): Modifier {
    val blurred = rememberGraphicsLayer()
    var at by remember { mutableStateOf(Offset.Zero) }
    val real = Build.VERSION.SDK_INT >= 31
    return this.clip(shape).onGloballyPositioned { at = it.positionInRoot() }
        .drawBehind {
            if (real) {
                blurred.renderEffect = BlurEffect(28.dp.toPx(), 28.dp.toPx(), TileMode.Clamp)
                blurred.record { drawRect(Night); translate(-at.x, -at.y) { drawLayer(source) } }
                drawLayer(blurred)
                drawRect(Night.copy(alpha = .3f))
            } else drawRect(Night.copy(alpha = .9f))
            drawRect(white(tint))
        }
        .border(1.dp, Brush.verticalGradient(0f to white(edge + .12f), .06f to white(edge), 1f to white(edge)), shape)
}

val cursor = SolidColor(Mint)
