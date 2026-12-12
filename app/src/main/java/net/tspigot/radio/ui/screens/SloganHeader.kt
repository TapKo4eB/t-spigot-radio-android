package net.tspigot.radio.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import net.tspigot.radio.R
import net.tspigot.radio.ui.theme.TSpigotRadioTheme

private val HeaderOuterTopPadding = 8.dp
private val HeaderOuterHorizontalPadding = 8.dp
private val SloganInnerTopPadding = 8.dp
private val SloganInnerHorizontalPadding = 8.dp
private val PillHorizontalPadding = 12.dp
private val PillVerticalPadding = 6.dp
private val PillCornerRadius = 8.dp
private val SloganTextColor = Color(0xFF888844)

internal sealed interface FloatTextSplit {
    data object Empty : FloatTextSplit
    data class TopOnly(val topLayout: TextLayoutResult) : FloatTextSplit
    data class BottomOnly(val bottomLayout: TextLayoutResult) : FloatTextSplit
    data class Split(
        val topLayout: TextLayoutResult,
        val bottomLayout: TextLayoutResult,
    ) : FloatTextSplit
}

internal fun splitTextAtOffset(text: String, splitOffset: Int): Pair<String, String> {
    val clamped = splitOffset.coerceIn(0, text.length)
    val rawTop = text.substring(0, clamped)
    val bottom = text.substring(clamped)
    val top = when {
        rawTop.endsWith("\r\n") -> rawTop.dropLast(2).trimEnd(' ', '\t')
        rawTop.endsWith('\n') -> rawTop.dropLast(1).trimEnd(' ', '\t')
        else -> rawTop.trimEnd(' ', '\t')
    }
    return top to bottom
}

internal fun resolveFloatTextSplit(
    text: String,
    textMeasurer: TextMeasurer,
    textStyle: TextStyle,
    narrowMaxWidthPx: Int,
    fullMaxWidthPx: Int,
    floatClearanceYPx: Int
): FloatTextSplit {
    if (text.isBlank() || (fullMaxWidthPx <= 0)) return FloatTextSplit.Empty

    if (narrowMaxWidthPx <= 0) {
        val bottomLayout = textMeasurer.measure(
            text = text,
            style = textStyle,
            constraints = Constraints(maxWidth = fullMaxWidthPx)
        )
        return FloatTextSplit.BottomOnly(bottomLayout)
    }

    val narrowLayout = textMeasurer.measure(
        text = text,
        style = textStyle,
        constraints = Constraints(maxWidth = narrowMaxWidthPx)
    )

    if (narrowMaxWidthPx < fullMaxWidthPx && isFirstLineForcedBreak(text, narrowLayout)) {
        val bottomLayout = textMeasurer.measure(
            text = text,
            style = textStyle,
            constraints = Constraints(maxWidth = fullMaxWidthPx)
        )
        return FloatTextSplit.BottomOnly(bottomLayout)
    }

    var splitLine = -1
    for (i in 0 until narrowLayout.lineCount) {
        if (narrowLayout.getLineTop(i) >= floatClearanceYPx) {
            splitLine = i
            break
        }
    }

    if (splitLine == -1) return FloatTextSplit.TopOnly(narrowLayout)
    if (splitLine == 0) {
        val bottomLayout = textMeasurer.measure(
            text = text,
            style = textStyle,
            constraints = Constraints(maxWidth = fullMaxWidthPx)
        )
        return FloatTextSplit.BottomOnly(bottomLayout)
    }

    val (topText, bottomText) = splitTextAtOffset(text, narrowLayout.getLineStart(splitLine))
    if (topText.isEmpty()) {
        if (bottomText.isBlank()) return FloatTextSplit.Empty
        val bottomLayout = textMeasurer.measure(
            text = bottomText,
            style = textStyle,
            constraints = Constraints(maxWidth = fullMaxWidthPx)
        )
        return FloatTextSplit.BottomOnly(bottomLayout)
    }

    val topLayout = textMeasurer.measure(
        text = topText,
        style = textStyle,
        constraints = Constraints(maxWidth = narrowMaxWidthPx)
    )
    if (bottomText.isBlank()) {
        return FloatTextSplit.TopOnly(topLayout)
    }

    val bottomLayout = textMeasurer.measure(
        text = bottomText,
        style = textStyle,
        constraints = Constraints(maxWidth = fullMaxWidthPx)
    )
    return FloatTextSplit.Split(topLayout = topLayout, bottomLayout = bottomLayout)
}

private fun isFirstLineForcedBreak(text: String, layout: TextLayoutResult): Boolean {
    if (layout.lineCount == 0) return false
    if (layout.lineCount == 1) return layout.didOverflowWidth

    val line0End = layout.getLineEnd(0, visibleEnd = true)
    if (line0End == 0) return text.firstOrNull() != '\n' && text.firstOrNull() != '\r'
    if (line0End >= text.length) return false

    val lastChar = text[line0End - 1]
    val nextChar = text[line0End]
    return !lastChar.isWhitespace() &&
        !nextChar.isWhitespace() &&
        lastChar != '-' &&
        lastChar != '/'
}

private fun TextLayoutResult.tightWidthPx(): Int {
    if (lineCount == 0) return 0
    var maxLineWidth = 0f
    for (i in 0 until lineCount) {
        val lineWidth = getLineRight(i) - getLineLeft(i)
        if (lineWidth > maxLineWidth) maxLineWidth = lineWidth
    }
    return ceil(maxLineWidth).toInt().coerceIn(0, size.width)
}

private fun TextLayoutResult.minLineLeft(): Float {
    if (lineCount == 0) return 0f
    var minLeft = getLineLeft(0)
    for (i in 1 until lineCount) {
        val left = getLineLeft(i)
        if (left < minLeft) minLeft = left
    }
    return minLeft
}

private fun TextLayoutResult.maxLineRight(): Float {
    if (lineCount == 0) return 0f
    var maxRight = getLineRight(0)
    for (i in 1 until lineCount) {
        val right = getLineRight(i)
        if (right > maxRight) maxRight = right
    }
    return maxRight
}

internal fun buildSloganBackgroundPath(
    topWidth: Float,
    bottomWidth: Float,
    stepY: Float,
    totalHeight: Float,
    cornerRadius: Float
): Path {
    if (bottomWidth <= topWidth || topWidth <= 0f || stepY <= 0f || stepY >= totalHeight) {
        val width = maxOf(topWidth, bottomWidth).coerceAtLeast(0f)
        val clampedR = minOf(cornerRadius, width / 2f, totalHeight / 2f).coerceAtLeast(0f)
        return Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, width, totalHeight),
                    cornerRadius = CornerRadius(clampedR, clampedR)
                )
            )
        }
    }

    val stepW = bottomWidth - topWidth
    val bottomH = totalHeight - stepY
    val rTR = minOf(cornerRadius, topWidth / 2f, stepY / 2f).coerceAtLeast(0f)
    val rInner = minOf(cornerRadius, stepW / 2f, stepY - rTR).coerceAtLeast(0f)
    val rBR = minOf(cornerRadius, bottomWidth / 2f, bottomH / 2f).coerceAtLeast(0f)
    val rStepR = minOf(cornerRadius, stepW / 2f, bottomH - rBR).coerceAtLeast(0f)
    val rTL = minOf(cornerRadius, topWidth - rTR, totalHeight / 2f).coerceAtLeast(0f)
    val rBL = minOf(cornerRadius, bottomWidth - rBR, totalHeight - rTL).coerceAtLeast(0f)

    return Path().apply {
        moveTo(rTL, 0f)
        lineTo(topWidth - rTR, 0f)
        if (rTR > 0f) {
            arcTo(
                rect = Rect(topWidth - 2f * rTR, 0f, topWidth, 2f * rTR),
                startAngleDegrees = -90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
        }
        lineTo(topWidth, stepY - rInner)
        if (rInner > 0f) {
            arcTo(
                rect = Rect(topWidth, stepY - 2f * rInner, topWidth + 2f * rInner, stepY),
                startAngleDegrees = 180f,
                sweepAngleDegrees = -90f,
                forceMoveTo = false
            )
        }
        lineTo(bottomWidth - rStepR, stepY)
        if (rStepR > 0f) {
            arcTo(
                rect = Rect(bottomWidth - 2f * rStepR, stepY, bottomWidth, stepY + 2f * rStepR),
                startAngleDegrees = -90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
        }
        lineTo(bottomWidth, totalHeight - rBR)
        if (rBR > 0f) {
            arcTo(
                rect = Rect(bottomWidth - 2f * rBR, totalHeight - 2f * rBR, bottomWidth, totalHeight),
                startAngleDegrees = 0f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
        }
        lineTo(rBL, totalHeight)
        if (rBL > 0f) {
            arcTo(
                rect = Rect(0f, totalHeight - 2f * rBL, 2f * rBL, totalHeight),
                startAngleDegrees = 90f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
        }
        lineTo(0f, rTL)
        if (rTL > 0f) {
            arcTo(
                rect = Rect(0f, 0f, 2f * rTL, 2f * rTL),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false
            )
        }
        close()
    }
}

@Composable
internal fun SloganWithFloatingNavButtons(
    sloganText: String,
    sloganAlphaProvider: () -> Float,
    sloganBackgroundAlphaProvider: () -> Float,
    blurRadius: Dp,
    modifier: Modifier = Modifier,
    showButtons: Boolean = true,
    buttons: @Composable () -> Unit
) {
    val textMeasurer = rememberTextMeasurer()
    val textStyle = LocalTextStyle.current.merge(TextStyle(color = SloganTextColor))
    val buttonsAlphaState = animateFloatAsState(
        targetValue = if (showButtons) 1f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "navButtonsAlpha"
    )
    val composeButtons by remember(showButtons) {
        derivedStateOf { showButtons || buttonsAlphaState.value > 0f }
    }
    val lastButtonsSize = remember { IntArray(2) }

    SubcomposeLayout(modifier = modifier.fillMaxWidth()) { constraints ->
        val outerTopPx = HeaderOuterTopPadding.roundToPx()
        val outerHorizontalPx = HeaderOuterHorizontalPadding.roundToPx()
        val sloganInnerTopPx = SloganInnerTopPadding.roundToPx()
        val sloganInnerHorizontalPx = SloganInnerHorizontalPadding.roundToPx()
        val pillPadHPx = PillHorizontalPadding.roundToPx()
        val pillPadVPx = PillVerticalPadding.roundToPx()

        val buttonConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val buttonPlaceables = if (composeButtons) {
            subcompose("buttons") {
                Box(modifier = Modifier.graphicsLayer { alpha = buttonsAlphaState.value }) {
                    buttons()
                }
            }.map { it.measure(buttonConstraints) }
        } else {
            emptyList()
        }
        val measuredButtonsWidth = buttonPlaceables.maxOfOrNull { it.width } ?: 0
        val measuredButtonsHeight = buttonPlaceables.maxOfOrNull { it.height } ?: 0
        if (measuredButtonsWidth > 0 && measuredButtonsHeight > 0) {
            lastButtonsSize[0] = measuredButtonsWidth
            lastButtonsSize[1] = measuredButtonsHeight
        }
        val buttonsWidth = if (measuredButtonsWidth > 0) measuredButtonsWidth else lastButtonsSize[0]
        val buttonsHeight = if (measuredButtonsHeight > 0) measuredButtonsHeight else lastButtonsSize[1]

        val maxWidth = constraints.maxWidth
        val sloganStartX = outerHorizontalPx + sloganInnerHorizontalPx
        val narrowPillMaxWidth = (maxWidth - sloganStartX - sloganInnerHorizontalPx - buttonsWidth - outerHorizontalPx)
            .coerceAtLeast(0)
        val fullPillMaxWidth = (maxWidth - sloganStartX - outerHorizontalPx - sloganInnerHorizontalPx)
            .coerceAtLeast(0)
        val narrowTextMaxWidth = (narrowPillMaxWidth - 2 * pillPadHPx).coerceAtLeast(0)
        val fullTextMaxWidth = (fullPillMaxWidth - 2 * pillPadHPx).coerceAtLeast(0)
        val floatClearanceY = (buttonsHeight - sloganInnerTopPx - pillPadVPx).coerceAtLeast(0)

        val split = resolveFloatTextSplit(
            text = sloganText,
            textMeasurer = textMeasurer,
            textStyle = textStyle,
            narrowMaxWidthPx = narrowTextMaxWidth,
            fullMaxWidthPx = fullTextMaxWidth,
            floatClearanceYPx = floatClearanceY
        )

        var sloganWidthPx = 0
        var sloganHeightPx = 0
        var sloganPlaceY = outerTopPx + sloganInnerTopPx

        when (split) {
            FloatTextSplit.Empty -> Unit
            is FloatTextSplit.TopOnly -> {
                sloganWidthPx = split.topLayout.tightWidthPx() + 2 * pillPadHPx
                sloganHeightPx = split.topLayout.size.height + 2 * pillPadVPx
            }
            is FloatTextSplit.BottomOnly -> {
                sloganWidthPx = split.bottomLayout.tightWidthPx() + 2 * pillPadHPx
                sloganHeightPx = split.bottomLayout.size.height + 2 * pillPadVPx
                sloganPlaceY = outerTopPx + buttonsHeight
            }
            is FloatTextSplit.Split -> {
                val topBgW = split.topLayout.tightWidthPx() + 2 * pillPadHPx
                val bottomBgW = split.bottomLayout.tightWidthPx() + 2 * pillPadHPx
                sloganWidthPx = maxOf(topBgW, bottomBgW)
                sloganHeightPx = split.topLayout.size.height + split.bottomLayout.size.height + 2 * pillPadVPx
            }
        }

        val sloganPlaceables = if (split == FloatTextSplit.Empty) {
            emptyList()
        } else {
            val widthDp = sloganWidthPx.toDp()
            val heightDp = sloganHeightPx.toDp()
            subcompose("slogan") {
                SloganPill(
                    fullText = sloganText,
                    split = split,
                    sloganAlphaProvider = sloganAlphaProvider,
                    sloganBackgroundAlphaProvider = sloganBackgroundAlphaProvider,
                    blurRadius = blurRadius,
                    modifier = Modifier.size(width = widthDp, height = heightDp)
                )
            }.map { it.measure(Constraints.fixed(sloganWidthPx, sloganHeightPx)) }
        }

        val buttonsBottom = outerTopPx + buttonsHeight
        val layoutHeight = if (split == FloatTextSplit.Empty) {
            buttonsBottom
        } else {
            maxOf(buttonsBottom, sloganPlaceY + sloganHeightPx)
        }
        val layoutWidth = if (constraints.hasBoundedWidth) {
            maxWidth
        } else {
            maxOf(
                outerHorizontalPx + buttonsWidth,
                sloganStartX + sloganWidthPx + outerHorizontalPx + sloganInnerHorizontalPx
            )
        }

        layout(layoutWidth, layoutHeight) {
            sloganPlaceables.forEach { placeable ->
                placeable.placeRelative(x = sloganStartX, y = sloganPlaceY)
            }
            val buttonsX = (layoutWidth - outerHorizontalPx - buttonsWidth).coerceAtLeast(0)
            buttonPlaceables.forEach { placeable ->
                placeable.placeRelative(x = buttonsX, y = outerTopPx)
            }
        }
    }
}

@Composable
private fun SloganPill(
    fullText: String,
    split: FloatTextSplit,
    sloganAlphaProvider: () -> Float,
    sloganBackgroundAlphaProvider: () -> Float,
    blurRadius: Dp,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .blur(blurRadius)
            .graphicsLayer { alpha = sloganAlphaProvider() }
            .semantics { text = AnnotatedString(fullText) }
    ) {
        val padH = PillHorizontalPadding.toPx()
        val padV = PillVerticalPadding.toPx()
        val cornerR = PillCornerRadius.toPx()
        val bgColor = Color.Black.copy(alpha = sloganBackgroundAlphaProvider())
        val isRtl = layoutDirection == LayoutDirection.Rtl

        fun drawPillPath(path: Path) {
            if (isRtl) {
                withTransform(
                    transformBlock = {
                        scale(scaleX = -1f, scaleY = 1f, pivot = Offset(size.width / 2f, 0f))
                    }
                ) {
                    drawPath(path = path, color = bgColor)
                }
            } else {
                drawPath(path = path, color = bgColor)
            }
        }

        fun TextLayoutResult.alignedX(isRtlLayout: Boolean): Float = if (isRtlLayout) {
            (size.width - padH) - maxLineRight()
        } else {
            padH - minLineLeft()
        }

        when (split) {
            FloatTextSplit.Empty -> Unit
            is FloatTextSplit.TopOnly -> {
                val path = buildSloganBackgroundPath(
                    topWidth = size.width,
                    bottomWidth = size.width,
                    stepY = size.height,
                    totalHeight = size.height,
                    cornerRadius = cornerR
                )
                drawPillPath(path)
                drawText(
                    textLayoutResult = split.topLayout,
                    topLeft = Offset(x = split.topLayout.alignedX(isRtl), y = padV)
                )
            }
            is FloatTextSplit.BottomOnly -> {
                val path = buildSloganBackgroundPath(
                    topWidth = size.width,
                    bottomWidth = size.width,
                    stepY = size.height,
                    totalHeight = size.height,
                    cornerRadius = cornerR
                )
                drawPillPath(path)
                drawText(
                    textLayoutResult = split.bottomLayout,
                    topLeft = Offset(x = split.bottomLayout.alignedX(isRtl), y = padV)
                )
            }
            is FloatTextSplit.Split -> {
                val topBgWidth = split.topLayout.tightWidthPx() + 2f * padH
                val bottomBgWidth = split.bottomLayout.tightWidthPx() + 2f * padH
                val stepY = padV + split.topLayout.size.height
                val path = buildSloganBackgroundPath(
                    topWidth = topBgWidth,
                    bottomWidth = bottomBgWidth,
                    stepY = stepY,
                    totalHeight = size.height,
                    cornerRadius = cornerR
                )
                drawPillPath(path)
                drawText(
                    textLayoutResult = split.topLayout,
                    topLeft = Offset(x = split.topLayout.alignedX(isRtl), y = padV)
                )
                drawText(
                    textLayoutResult = split.bottomLayout,
                    topLeft = Offset(x = split.bottomLayout.alignedX(isRtl), y = stepY)
                )
            }
        }
    }
}

@Composable
private fun PreviewHeader(sloganText: String) {
    TSpigotRadioTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(modifier = Modifier.fillMaxWidth()) {
                SloganWithFloatingNavButtons(
                    sloganText = sloganText,
                    sloganAlphaProvider = { 1f },
                    sloganBackgroundAlphaProvider = { 0.35f },
                    blurRadius = 0.dp
                ) {
                    Row {
                        IconButton(onClick = {}) {
                            Icon(painter = painterResource(id = R.drawable.settings), contentDescription = null)
                        }
                        IconButton(onClick = {}) {
                            Icon(painter = painterResource(id = R.drawable.music_history), contentDescription = null)
                        }
                        IconButton(onClick = {}) {
                            Icon(painter = painterResource(id = R.drawable.bookmarks), contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Portrait Short Slogan", widthDp = 360, heightDp = 160)
@Composable
private fun SloganHeaderShortPreview() {
    PreviewHeader(sloganText = "only real music")
}

@Preview(name = "Portrait Wrapping Slogan", widthDp = 360, heightDp = 220)
@Composable
private fun SloganHeaderWrapPreview() {
    PreviewHeader(
        sloganText = "t spigot radio — broadcasting pure music around the clock with zero interruptions and real human taste"
    )
}

@Preview(name = "Compact Landscape", widthDp = 700, heightDp = 160)
@Composable
private fun SloganHeaderLandscapePreview() {
    PreviewHeader(
        sloganText = "t spigot radio — broadcasting pure music around the clock with zero interruptions"
    )
}

@Preview(name = "Side-by-Side Pane", widthDp = 420, heightDp = 200)
@Composable
private fun SloganHeaderSideBySidePreview() {
    PreviewHeader(
        sloganText = "t spigot radio — broadcasting pure music around the clock with zero interruptions and real human taste"
    )
}
