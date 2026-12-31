package com.xingxuan.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xingxuan.tv.R

private val AmberInk = Color(0xFF925809)

@Composable
internal fun SubmitAppButton(modifier: Modifier, onFocus: (Boolean) -> Unit, onClick: () -> Unit) {
    SubmitPill(modifier.widthIn(max = 314.dp), onFocus = onFocus, onClick = onClick) {
        QrGlyph()
        BasicText(
            stringResource(R.string.submit_app), style = ts(27, 600), maxLines = 1,
            autoSize = TextAutoSize.StepBased(22.sp, 27.sp),
        )
    }
}

/** Keep the outer spacing outside the measured pill in both the top bar and the dialog. */
@Composable
private fun SubmitPill(
    modifier: Modifier, dark: Boolean = false, onFocus: (Boolean) -> Unit = {},
    onClick: () -> Unit, content: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val progress = animateFloatAsState(if (focused) 1f else 0f, tween(FOCUS_MS, easing = TvEase), label = "submit")
    Row(
        modifier
            .padding(9.dp)
            .tvClickable(
                scale = { 1f + 0.05f * progress.value },
                onFocus = { focused = it; onFocus(it) }, onClick = onClick,
            )
            .graphicsLayer {
                shape = CircleShape
                if (!Perf.lite) {
                    shadowElevation = (8.dp + 10.dp * progress.value).toPx()
                    spotShadowColor = Palette.honey
                }
            }
            .background(if (dark) Palette.espresso else Palette.surface, CircleShape)
            .height(if (dark) 68.dp else 74.dp)
            .widthIn(min = if (dark) 176.dp else 216.dp)
            .padding(horizontal = if (dark) 34.dp else 26.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun QrGlyph() {
    Canvas(Modifier.size(30.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            fun finder(x: Float, y: Float) {
                drawRect(Palette.text, Offset(x, y), Size(8f, 8f), style = Stroke(1.8f))
                drawRect(Palette.text, Offset(x + 2.5f, y + 2.5f), Size(3f, 3f))
            }
            finder(1.5f, 1.5f)
            finder(14.5f, 1.5f)
            finder(1.5f, 14.5f)
            drawRect(Palette.text, Offset(14f, 14f), Size(3f, 6f))
            drawRect(Palette.text, Offset(17f, 17f), Size(3f, 3f))
            drawRect(Palette.text, Offset(20f, 14f), Size(3f, 3f))
            drawRect(Palette.text, Offset(20f, 20f), Size(3f, 3f))
        }
    }
}

@Composable
internal fun SubmitAppDialog(onDismiss: () -> Unit) {
    DialogPanel(onDismiss, surface = Palette.surface, padding = 60.dp, dimAmount = 0.22f) { ok, close ->
        Row(
            Modifier.width(1052.dp).heightIn(min = 520.dp),
            horizontalArrangement = Arrangement.spacedBy(80.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SubmitCode()
            Column {
                Txt(
                    stringResource(R.string.submit_badge), ts(23, 500, AmberInk),
                    Modifier.background(Palette.honeySoft, CircleShape).padding(horizontal = 18.dp, vertical = 7.dp),
                )
                BasicText(
                    stringResource(R.string.submit_title), Modifier.padding(top = 18.dp),
                    style = ts(54, 700, tracking = -0.02f), maxLines = 1,
                    autoSize = TextAutoSize.StepBased(36.sp, 54.sp, 2.sp),
                )
                Txt(
                    stringResource(R.string.submit_subtitle), ts(24, 400, Palette.body, lineHeight = 34.sp),
                    Modifier.padding(top = 8.dp),
                )
                Column(Modifier.padding(top = 38.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    SubmitStep(1, stringResource(R.string.submit_step_scan))
                    SubmitStep(2, stringResource(R.string.submit_step_details))
                    SubmitStep(3, stringResource(R.string.submit_step_review))
                }
                Row(
                    Modifier.padding(top = 40.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    SubmitPill(Modifier.focusRequester(ok).lockRowEdges(first = true, last = true), dark = true, onClick = { close(onDismiss) }) {
                        Txt(stringResource(R.string.submit_confirm), ts(26, 600, Color.White), maxLines = 1)
                    }
                    BackGlyph()
                    Txt(stringResource(R.string.submit_back_hint), ts(22, 400, Palette.secondary))
                }
            }
        }
    }
}

@Composable
private fun SubmitCode() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        val board = RoundedCornerShape(30.dp)
        Box(
            Modifier.size(376.dp)
                .graphicsLayer { shape = board; if (!Perf.lite) shadowElevation = 16.dp.toPx() }
                .background(Color.White, board)
                .border(1.5.dp, Palette.separator, board),
            contentAlignment = Alignment.Center,
        ) {
            // Keep even the decorative corners outside the encoder's four-module quiet zone.
            QrCode(SUBMIT_APP_URL, 344.dp)
            Canvas(Modifier.matchParentSize()) {
                val inset = 13.dp.toPx()
                val reach = 52.dp.toPx()
                val corner = Path().apply {
                    moveTo(inset, reach)
                    lineTo(inset, inset + 14.dp.toPx())
                    quadraticTo(inset, inset, inset + 14.dp.toPx(), inset)
                    lineTo(reach, inset)
                }
                repeat(4) { i ->
                    rotate(90f * i) {
                        drawPath(corner, Palette.honey, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                    }
                }
            }
        }
        Txt(
            SUBMIT_APP_URL.removePrefix("https://"), ts(23, 500),
            Modifier.background(Palette.honeySoft, CircleShape).padding(horizontal = 24.dp, vertical = 9.dp),
        )
    }
}

@Composable
private fun SubmitStep(number: Int, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(Palette.honeySoft, CircleShape), contentAlignment = Alignment.Center) {
            Txt(number.toString(), ts(24, 600, AmberInk))
        }
        Txt(text, ts(24, 400, lineHeight = 33.sp))
    }
}

@Composable
private fun BackGlyph() {
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            val arrow = Path().apply {
                moveTo(9f, 3f)
                lineTo(2f, 10f)
                lineTo(9f, 17f)
                moveTo(2f, 10f)
                lineTo(16f, 10f)
                cubicTo(24f, 10f, 24f, 21f, 16f, 21f)
                lineTo(11f, 21f)
            }
            drawPath(arrow, Palette.secondary, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
