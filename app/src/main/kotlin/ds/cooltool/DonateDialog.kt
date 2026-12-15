package ds.cooltool

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ds.cooltool.cockpit.component.CtButton
import ds.cooltool.cockpit.component.CtButtonShape
import ds.cooltool.cockpit.component.CtButtonStyle
import ds.cooltool.cockpit.component.CtDialog
import ds.cooltool.cockpit.component.CtIconButton
import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.cockpit.text.CtText
import ds.cooltool.cockpit.theme.Cockpit
import ds.cooltool.cockpit.theme.remoteScrollArea

/** A crypto donation address; [network] tells donors which chains it accepts. */
internal data class DonationAddress(val coin: String, val network: String, val address: String)

/** Self-custody donation addresses. TRON has no standard payment URI, so donors copy the address. */
internal val DonationAddresses = listOf(
    DonationAddress("USDT", "TRON (TRC20)", "TSkcuzN2eWhbA6RJ3GKaWqfzoaAWra5Mmi"),
    DonationAddress("USDT · USDC", "BNB Chain (BEP20) · Ethereum · Base · Arbitrum · Polygon",
        "0x7A8bd67620316DF19109Fc7404840B69c9033eBf"),
    DonationAddress("BTC", "Bitcoin", "bc1q4ukah93l9f40j78cmm38xy6ts4wkw27dzxcdjr"),
)

@Composable
internal fun DonateDialog(dismiss: () -> Unit) {
    val c = Cockpit.colors
    val type = Cockpit.type
    val context = LocalContext.current
    var copied by rememberSaveable { mutableStateOf<String?>(null) }
    CtDialog(
        dismiss, stringResource(R.string.menu_donate),
        actions = { CtButton(stringResource(R.string.action_ok), dismiss, style = CtButtonStyle.Accent, shape = CtButtonShape.Pill) },
    ) {
        val scroll = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 420.dp)
                .remoteScrollArea(scroll).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            DonationAddresses.forEach { item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CtText(item.coin, type.fieldLabel)
                        CtText(item.network, type.secondary, color = c.fg2)
                        CtText(item.address, type.dataSmall, color = c.accent)
                    }
                    CtIconButton(
                        if (copied == item.address) CockpitIcon.Check else CockpitIcon.Copy,
                        stringResource(R.string.donate_copy_address, item.coin, item.network),
                        { if (context.copyToClipboard(item.address)) copied = item.address },
                    )
                }
            }
        }
    }
}

private fun Context.copyToClipboard(text: String): Boolean {
    val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
    clipboard.setPrimaryClip(ClipData.newPlainText(text, text))
    return true
}
