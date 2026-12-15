package online.shpyn.easy.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import online.shpyn.easy.core.device.DeviceCode

/**
 * Recovery by code (contracts/subscriptions-api.md "Восстановление на телефоне"): the code of this installation,
 * "Отправить код", "Обновить" and "Помощь". The code is shown only when the server issued it; there is no local
 * stand-in. [compact]: inside the subscriptions screen, without the help button.
 */
@Composable
fun RecoveryCard(
    state: EasyUiState,
    title: String,
    onSend: (String) -> Unit,
    onRefresh: () -> Unit,
    onHelp: (() -> Unit)?,
    onOtherWays: (() -> Unit)?,
    onCabinet: (() -> Unit)? = null,
    onCollapse: (() -> Unit)? = null,
) {
    val activity = androidx.activity.compose.LocalActivity.current as? EasyMainActivity
    val latest = rememberUpdatedState(state)
    // A first launch offline has no code yet. Retry only while this card is visible.
    LaunchedEffect(activity, state.deviceCode, state.device) {
        if (activity == null || state.device == EasyUiState.DeviceView.NOT_CONFIGURED ||
            state.device == EasyUiState.DeviceView.REVOKED) return@LaunchedEffect
        activity.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val retrying = latest.value.device == EasyUiState.DeviceView.UNAVAILABLE
                kotlinx.coroutines.delay(if (retrying) 30_000L else 15_000L)
                val s = latest.value
                if (!s.deviceSyncing && !s.busy && s.pending == null && s.device != EasyUiState.DeviceView.UNKNOWN)
                    activity.pollCode()
            }
        }
    }
    Card {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = ShpunColors.Text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                // #32: an opened "add" form can be folded back without leaving the screen.
                onCollapse?.let { collapse ->
                    Row(
                        Modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button, onClick = collapse).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ShpunIconView(ShpunIcon.CHEVRON, ShpunColors.Text, 20.dp, 2.4f, Modifier.rotate(-90f))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.easy_collapse), color = ShpunColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // A failed code refresh is shown here, next to the code, and never over the VPN status (#32).
            if (state.deviceError) Notice(stringResource(R.string.easy_code_refresh_failed), NoticeKind.ERROR)
            val code = state.deviceCode
            when {
                state.device == EasyUiState.DeviceView.REVOKED ->
                    Notice(stringResource(R.string.easy_code_revoked), NoticeKind.WARNING)
                state.device == EasyUiState.DeviceView.NOT_CONFIGURED ->
                    Notice(stringResource(R.string.easy_code_unavailable), NoticeKind.INFO, announce = false)
                code != null -> {
                    Text(stringResource(R.string.easy_code_title), color = ShpunColors.Muted, fontSize = 18.sp)
                    val shown = DeviceCode.display(code)
                    Text(
                        shown, color = ShpunColors.Text, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace, letterSpacing = 4.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = code.toList().joinToString(" ") },
                    )
                    Notice(stringResource(R.string.easy_code_hint), NoticeKind.INFO, announce = false)
                    WideButton(stringResource(R.string.easy_code_send), primary = true) { onSend(shown) }
                    onCabinet?.let { WideButton(stringResource(R.string.easy_open_cabinet), onClick = it) }
                }
                else -> Notice(stringResource(R.string.easy_code_waiting), NoticeKind.INFO, announce = false)
            }
            if (state.device != EasyUiState.DeviceView.NOT_CONFIGURED && state.device != EasyUiState.DeviceView.REVOKED) {
                WideButton(stringResource(if (state.deviceSyncing) R.string.easy_testing_update else R.string.easy_update),
                    enabled = !state.deviceSyncing, onClick = onRefresh)
            }
            onOtherWays?.let { WideButton(stringResource(R.string.easy_code_other_ways), onClick = it) }
            onHelp?.let { WideButton(stringResource(R.string.easy_help), onClick = it) }
        }
    }
}

/** Confirmation on the device for a binding by an owner the server could not prove (contract step 3). */
@Composable
fun PendingDialog(state: EasyUiState, onAnswer: (Boolean) -> Unit) {
    val p = state.pending ?: return
    AlertDialog(
        onDismissRequest = {}, // must be answered or left to expire; never dismissed by a stray tap
        containerColor = Color(0xFF161B26),
        title = { Text(stringResource(R.string.easy_confirm_title), fontSize = 22.sp, color = ShpunColors.Text, fontWeight = FontWeight.Bold) },
        text = { Notice(stringResource(R.string.easy_confirm_text, p.buyer), NoticeKind.WARNING, announce = false) },
        confirmButton = {
            TextButton(onClick = { onAnswer(true) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(if (state.canReplace) R.string.easy_accept_start else R.string.easy_confirm_accept), fontSize = 19.sp, color = ShpunColors.Ok, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.easy_confirm_reject), fontSize = 19.sp, color = ShpunColors.Text)
            }
        },
    )
}
