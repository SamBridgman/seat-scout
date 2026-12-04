package edu.bu.seatscout

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp

internal val GlassEaseOut = CubicBezierEasing(.23f, 1f, .32f, 1f)
internal val GlassMorph = CubicBezierEasing(.77f, 0f, .175f, 1f)
internal val PhotoGlassTint = Color(0xFF382539)

internal class GlassScene(val layer: GraphicsLayer) {
    var origin = Offset.Zero
}

@Composable
internal fun rememberGlassScene(): GlassScene? {
    if (Build.VERSION.SDK_INT < 31) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassScene(layer) }
}

internal fun Modifier.recordGlassBackdrop(scene: GlassScene?): Modifier {
    if (scene == null) return this
    return onGloballyPositioned { scene.origin = it.positionInRoot() }
        .drawWithContent {
            if (!drawContext.canvas.nativeHardwareAccelerated()) {
                drawContent()
            } else {
                scene.layer.record { this@drawWithContent.drawContent() }
                drawLayer(scene.layer)
            }
        }
}

@Composable
internal fun Modifier.glassSurface(
    shape: CornerBasedShape,
    color: Color,
    scene: GlassScene? = null,
    dark: Boolean = isSystemInDarkTheme()
): Modifier {
    val lens = if (scene != null) rememberGraphicsLayer() else null
    var origin by remember { mutableStateOf(Offset.Zero) }
    val position = if (scene == null) Modifier else Modifier.onGloballyPositioned { origin = it.positionInRoot() }
    val rim = remember(dark) {
        Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (dark) .48f else .96f),
            Color.White.copy(alpha = if (dark) .14f else .22f),
            Color(0xFF865E75).copy(alpha = if (dark) .55f else .34f)
        ))
    }
    return clip(shape).then(position).drawWithCache {
        if (lens != null && Build.VERSION.SDK_INT >= 31 && size.width > 0 && size.height > 0) {
            val blur = 7.dp.toPx()
            val frost = AndroidRenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
            val effect = if (Build.VERSION.SDK_INT >= 33) {
                val radius = shape.topStart.toPx(size, this).coerceAtMost(size.minDimension / 2)
                GlassOptics.create(frost, size.width, size.height, radius, 7.dp.toPx())
            } else frost
            lens.renderEffect = effect.asComposeRenderEffect()
        }
        val sheen = Brush.verticalGradient(
            0f to Color.White.copy(alpha = if (dark) .25f else .60f),
            .58f to Color.Transparent,
            1f to Color(0xFF523247).copy(alpha = if (dark) .24f else .09f)
        )
        onDrawBehind {
            val canSample = scene != null && lens != null && scene.layer.size.width > 0 &&
                drawContext.canvas.nativeHardwareAccelerated()
            if (canSample) {
                // Replay a single scene layer into each lens at the control's position.
                val shift = scene.origin - origin
                lens.record { translate(shift.x, shift.y) { drawLayer(scene.layer) } }
                drawLayer(lens)
            }
            drawRect(color.copy(alpha = if (!canSample) 1f else if (dark) .72f else .57f))
            drawRect(sheen)
        }
    }.border(1.dp, rim, shape)
}

@Composable
internal fun Modifier.glassPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .97f else 1f, tween(140, easing = GlassEaseOut), label = "Glass press")
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
internal fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    content: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val source = remember { MutableInteractionSource() }
    val filled = enabled && prominent
    val tint = if (filled) colors.primary else lerp(colors.surface, colors.primaryContainer, .45f)
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).glassPress(source)
            .glassSurface(CircleShape, tint, dark = if (filled) !dark else dark),
        enabled = enabled,
        shape = CircleShape,
        interactionSource = source,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = if (filled) colors.onPrimary else colors.onSurface,
            disabledContainerColor = Color.Transparent
        ),
        content = content
    )
}

private fun androidx.compose.ui.graphics.Canvas.nativeHardwareAccelerated(): Boolean =
    nativeCanvas.isHardwareAccelerated

@RequiresApi(33)
private object GlassOptics {
    fun create(blur: AndroidRenderEffect, width: Float, height: Float, radius: Float, strength: Float): AndroidRenderEffect {
        val shader = RuntimeShader(
            """
            uniform shader content;
            uniform float2 size;
            uniform float radius;
            uniform float strength;

            half4 main(float2 p) {
                float2 local = p - size * 0.5;
                float2 q = abs(local) - size * 0.5 + radius;
                float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius;
                float rim = smoothstep(-max(radius * 0.65, 1.0), 0.0, distance);
                float2 outward = normalize(max(q, 0.0) + step(q.yx, q) * 0.001) * sign(local);
                float2 bent = clamp(p - outward * strength * rim * rim, float2(0.5), size - 0.5);
                return content.eval(bent);
            }
            """.trimIndent()
        )
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("strength", strength)
        return AndroidRenderEffect.createChainEffect(AndroidRenderEffect.createRuntimeShaderEffect(shader, "content"), blur)
    }
}
