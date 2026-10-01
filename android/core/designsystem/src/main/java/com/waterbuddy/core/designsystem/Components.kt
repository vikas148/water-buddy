package com.waterbuddy.core.designsystem

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The main action on every screen: a chunky button standing on a darker lip, that presses down
 * onto it when touched (with a little buzz).
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = LocalHapticFeedback.current
    val lip = 5.dp
    val push by animateDpAsState(if (pressed && enabled) lip else 0.dp, tween(60), label = "press")
    val shape = RoundedCornerShape(20.dp)
    val face = if (enabled) WaterColors.Blue else Color(0xFFB9C6DC)
    val under = if (enabled) WaterColors.BlueDeep else Color(0xFF9DABC2)
    Box(modifier.height(58.dp + lip)) {
        Box(Modifier.fillMaxWidth().height(58.dp).offset(y = lip).clip(shape).background(under))
        Box(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .offset(y = push)
                .clip(shape)
                .background(Brush.verticalGradient(listOf(if (enabled) WaterColors.BlueLight else face, face)))
                .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                leadingIcon?.let { Icon(it, contentDescription = null, tint = Color.White) }
                Text(text, style = MaterialTheme.typography.titleMedium, color = Color.White)
                trailingIcon?.let { Icon(it, contentDescription = null, tint = Color.White) }
            }
        }
    }
}

/** White pill with a round blue arrow, as on the splash screen. */
@Composable
fun LightPillButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = Color.White,
        shadowElevation = 8.dp,
        modifier = modifier.height(58.dp),
    ) {
        Row(
            Modifier.padding(start = 28.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text, style = MaterialTheme.typography.titleMedium, color = WaterColors.Blue, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
            icon?.let {
                Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(it, contentDescription = null, tint = WaterColors.Blue)
                }
            }
        }
    }
}

/** Round blue "next" button used on the onboarding pages. */
@Composable
fun RoundNextButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(60.dp)
            .shadow(10.dp, CircleShape, spotColor = WaterColors.Blue)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(WaterColors.BlueLight, WaterColors.BlueDeep)))
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White)
    }
}

/** Frosted white card that sits on top of the pond scene. */
@Composable
fun FrostedCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surface = MaterialTheme.colorScheme.surface
    Column(
        modifier
            .shadow(6.dp, shape, ambientColor = Color(0x331D2B4F), spotColor = Color(0x331D2B4F))
            .clip(shape)
            .background(surface.copy(alpha = 0.92f))
            .border(1.dp, Color.White.copy(alpha = 0.6f), shape)
            .padding(padding),
        content = content,
    )
}

/** Card-like choice with an icon, e.g. Low / Moderate / High activity. */
@Composable
fun ChoiceCard(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surface)
            .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant), shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.primary else colors.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (selected) colors.primary else colors.onSurface)
    }
}

/** Square frosted tile with a coloured icon, e.g. Snooze / Skip / Pet Olli on home. */
@Composable
fun IconTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .shadow(4.dp, shape, ambientColor = Color(0x221D2B4F), spotColor = Color(0x221D2B4F))
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** "● ● ●  2/3" progress for multi-step flows. */
@Composable
fun StepIndicator(current: Int, total: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(total) { i ->
            val active = i + 1 == current
            Box(
                Modifier
                    .height(8.dp)
                    .width(if (active) 22.dp else 8.dp)
                    .clip(CircleShape)
                    .background(if (i + 1 <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text("$current/$total", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Glassy circular progress, like the "6 / 8 glasses" ring on home.
 * [progress] is 0..1 (values above 1 show a full ring).
 */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    stroke: Dp = 16.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    // Springs forward with a little overshoot when a glass is logged.
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val px = stroke.toPx()
            val inset = px / 2
            val arcSize = Size(size.width - px, size.height - px)
            // Glass disc behind the ring.
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color(0xFFBFE3FF).copy(alpha = 0.45f))),
                radius = size.minDimension / 2 - px,
            )
            drawArc(Color.White.copy(alpha = 0.55f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(px))
            drawArc(
                Brush.sweepGradient(listOf(WaterColors.BlueLight, WaterColors.Blue, WaterColors.BlueDeep, WaterColors.BlueLight)),
                startAngle = -90f,
                sweepAngle = 360f * animated.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(px, cap = StrokeCap.Round),
            )
        }
        content()
    }
}

/** White speech bubble with a small tail pointing down-left toward the pet. */
@Composable
fun SpeechBubble(text: String, modifier: Modifier = Modifier) {
    val bubble = GenericShape { size, _ ->
        val r = 36f
        val tail = 22f
        addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height - tail, r, r))
        moveTo(size.width * 0.18f, size.height - tail - 1f)
        lineTo(size.width * 0.10f, size.height)
        lineTo(size.width * 0.34f, size.height - tail - 1f)
        close()
    }
    Box(
        modifier
            .shadow(6.dp, bubble, ambientColor = Color(0x331D2B4F), spotColor = Color(0x331D2B4F))
            .background(MaterialTheme.colorScheme.surface, bubble)
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 18.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Title + optional trailing content row used above sections. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        trailing()
    }
}
