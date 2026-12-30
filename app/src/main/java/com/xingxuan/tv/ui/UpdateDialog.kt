package com.xingxuan.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.TextUnitType
import androidx.compose.ui.unit.dp
import com.xingxuan.tv.R
import com.xingxuan.tv.data.Abi
import com.xingxuan.tv.data.AppEntry
import com.xingxuan.tv.data.formatSize
import com.xingxuan.tv.install.InstallState
import kotlinx.coroutines.delay

/**
 * 星选 TV's own update, as a plain tvOS alert: icon, version, size, a few lines of what's new, and two stacked
 * buttons. While downloading, the first button shows the percentage (press again to cancel) over a thin progress
 * line; Back / 稍后 closes it and a started download carries on.
 */
@Composable
fun UpdateDialog(self: AppEntry, state: InstallState?, onDismiss: () -> Unit) {
    val nav = LocalNav.current
    val first = remember { FocusRequester() }
    val size = remember(self) { Abi.pick(self.release.assets)?.size }
    val notes = self.release.notes.take(3)
    val progress = when (state) {
        is InstallState.Downloading -> state.progress
        InstallState.Verifying, InstallState.Installing -> 1f
        else -> null
    }

    DialogPanel(onDismiss) {
        Column(Modifier.width(720.dp).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(R.mipmap.ic_launcher), null,
                Modifier.size(128.dp).graphicsLayer { shadowElevation = 14.dp.toPx(); shape = RoundedCornerShape(30.dp); clip = false },
            )
            Txt(stringResource(R.string.update_dialog_title, self.release.tag.removePrefix("v").take(16)), ts(40, 600), Modifier.padding(top = 30.dp))
            Txt(
                listOfNotNull(stringResource(R.string.update_dialog_new_version), size?.takeIf { it > 0 }?.let(::formatSize)).joinToString(" · "),
                ts(24, 400, Palette.secondary), Modifier.padding(top = 8.dp),
            )
            if (notes.isNotEmpty()) {
                Txt(
                    notes.joinToString("\n"),
                    ts(25, 400, Palette.body, lineHeight = TextUnit(40f, TextUnitType.Sp)).copy(textAlign = TextAlign.Center),
                    Modifier.padding(top = 28.dp), maxLines = 6,
                )
            }
            val shown by animateFloatAsState(progress ?: 0f, tween(300), label = "progress")
            Box(Modifier.padding(top = 36.dp).width(480.dp).height(6.dp).clip(RoundedCornerShape(50))
                .background(if (progress != null) Palette.separator else Color.Transparent)) {
                if (progress != null) Box(Modifier.fillMaxHeight().fillMaxWidth(shown.coerceIn(0.02f, 1f)).clip(RoundedCornerShape(50)).background(Palette.systemBlue))
            }
            Column(Modifier.padding(top = 26.dp), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PillButton(primaryLabel(state), Modifier.focusRequester(first), minWidth = 520.dp, height = 76.dp,
                    enabled = state != InstallState.Verifying && state != InstallState.Installing) { nav.primary(self) }
                PillButton(stringResource(R.string.action_later), minWidth = 520.dp, height = 76.dp, onClick = onDismiss)
            }
            (state as? InstallState.Failed)?.let {
                Txt(it.message, ts(22, 400, Palette.secondary), Modifier.padding(top = 20.dp), maxLines = 2)
            }
        }
    }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
}

@Composable
private fun primaryLabel(state: InstallState?): String = when (state) {
    is InstallState.Downloading -> if (state.indeterminate || state.bytes == 0L) {
        stringResource(R.string.update_btn_downloading_indet)
    } else {
        stringResource(R.string.update_btn_downloading_pct, (state.progress * 100).toInt())
    }
    InstallState.Verifying -> stringResource(R.string.update_btn_verifying)
    InstallState.Installing -> stringResource(R.string.update_btn_installing)
    is InstallState.Failed -> stringResource(R.string.action_retry)
    else -> stringResource(R.string.action_update_now)
}
