package io.nekohasekai.sfa.compose.screen.am

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.nekohasekai.sfa.bg.A2MConfigDecorations
import io.nekohasekai.sfa.bg.AdBlockSessionState
import io.nekohasekai.sfa.bg.BoxService
import io.nekohasekai.sfa.compose.base.UiEvent
import io.nekohasekai.sfa.compose.base.rememberApplyServiceChangeNotifier
import io.nekohasekai.sfa.compose.screen.dashboard.DashboardViewModel
import io.nekohasekai.sfa.compose.topbar.LocalScaffoldPadding
import io.nekohasekai.sfa.constant.Status
import io.nekohasekai.sfa.database.Settings
import kotlinx.coroutines.delay

/** Réglages réseau regroupés dans un seul écran et appliqués au moteur réel. */
@Composable
fun A2MNetworkDnsScreen(
    serviceStatus: Status,
    dashboardViewModel: DashboardViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scaffoldPadding = LocalScaffoldPadding.current
    val notifyApplyChange = rememberApplyServiceChangeNotifier(serviceStatus)
    val adBlockState by BoxService.adBlockSessionState.collectAsState()

    var dnsEnabled by remember { mutableStateOf(Settings.dnsOverrideEnabled) }
    var dnsType by remember {
        mutableStateOf(A2MConfigDecorations.normalizeDnsType(Settings.dnsRemoteType) ?: "https")
    }
    var dnsServer by remember { mutableStateOf(Settings.dnsRemoteServer) }
    var bootstrap by remember { mutableStateOf(Settings.dnsBootstrapServer) }
    var adBlock by remember { mutableStateOf(Settings.adBlockEnabled) }
    var mtuMode by remember { mutableStateOf(Settings.engineMtuMode) }
    var mtuCustom by remember { mutableStateOf(Settings.engineMtuCustom) }
    var mtuText by remember { mutableStateOf(Settings.engineMtuCustom.toString()) }
    var stackMode by remember { mutableStateOf(Settings.engineStackMode) }
    var muxEnabled by remember { mutableStateOf(Settings.engineMuxEnabled) }
    var logLevel by remember { mutableStateOf(Settings.engineLogLevel) }

    val dnsValid = A2MConfigDecorations.isValidDnsServer(dnsServer)
    val bootstrapValid = A2MConfigDecorations.isIpLiteral(bootstrap.trim())
    val mtuValid = mtuCustom in 576..1500

    val firstRun = remember { mutableStateOf(true) }
    LaunchedEffect(dnsEnabled, dnsType, dnsServer, bootstrap, adBlock, mtuMode, mtuCustom, stackMode, muxEnabled, logLevel) {
        if (firstRun.value) {
            firstRun.value = false
            return@LaunchedEffect
        }
        if (dnsEnabled && (!dnsValid || !bootstrapValid)) return@LaunchedEffect
        if (mtuMode == "custom" && !mtuValid) return@LaunchedEffect
        Settings.dnsOverrideEnabled = dnsEnabled
        Settings.dnsRemoteType = dnsType
        Settings.dnsRemoteServer = dnsServer.trim()
        Settings.dnsBootstrapServer = bootstrap.trim()
        Settings.adBlockEnabled = adBlock
        Settings.engineMtuMode = mtuMode
        Settings.engineMtuCustom = mtuCustom
        Settings.engineStackMode = stackMode
        Settings.engineMuxEnabled = muxEnabled
        Settings.engineLogLevel = logLevel
        delay(700)
        notifyApplyChange(UiEvent.ApplyServiceChange.Mode.Reload)
    }

    Column(
        modifier = modifier.fillMaxSize().background(A2MColors.BackgroundBrush).padding(scaffoldPadding)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            A2MSubScreenHeader(
                title = "Réseau et DNS",
                subtitle = "DNS, protection et paramètres du tunnel au même endroit.",
                onBack = onBack,
            )

            A2MSettingsGroup(title = "Protection", icon = Icons.Filled.Shield) {
                A2MSettingSwitchRow(
                    icon = Icons.Filled.Shield,
                    title = "Ad blocker",
                    subtitle = when (adBlockState) {
                        AdBlockSessionState.Active -> "Actif dans la session du tunnel"
                        AdBlockSessionState.Loading -> "Chargement des règles…"
                        AdBlockSessionState.Failed -> "Échec : configuration sans règles appliquée"
                        AdBlockSessionState.Error -> "Échec du rechargement"
                        AdBlockSessionState.Disabled -> "Activé au prochain démarrage du tunnel"
                    },
                    checked = adBlock,
                    onCheckedChange = { adBlock = it },
                )
            }

            A2MSettingsGroup(title = "DNS du tunnel", icon = Icons.Filled.Dns) {
                A2MSettingSwitchRow(
                    icon = Icons.Filled.Dns,
                    title = "DNS personnalisé",
                    subtitle = "Remplace le DNS déclaré par le profil",
                    checked = dnsEnabled,
                    onCheckedChange = { dnsEnabled = it },
                )
                if (dnsEnabled) {
                    SubScreenCard {
                        Text("Type de DNS distant", style = MaterialTheme.typography.labelMedium, color = A2MColors.Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("https" to "DoH", "tls" to "DoT", "quic" to "DoQ", "udp" to "UDP").forEach { (id, label) ->
                                A2MQuickChip(label = label, selected = dnsType == id, onClick = { dnsType = id })
                            }
                        }
                        A2MOutlinedField(value = dnsServer, onValueChange = { dnsServer = it }, placeholder = "1.1.1.1")
                        if (!dnsValid) Text("Serveur DNS invalide.", color = MaterialTheme.colorScheme.error)
                        Text("DNS bootstrap direct", style = MaterialTheme.typography.labelMedium, color = A2MColors.Muted)
                        A2MOutlinedField(value = bootstrap, onValueChange = { bootstrap = it }, placeholder = "1.1.1.1")
                        if (!bootstrapValid) Text("Le bootstrap doit être une adresse IP.", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            A2MSettingsGroup(title = "Moteur VPN", icon = Icons.Filled.Memory) {
                SubScreenCard {
                    Text("MTU", style = MaterialTheme.typography.labelMedium, color = A2MColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("auto" to "Auto", "1280" to "1280", "1500" to "1500", "custom" to "Personnalisé").forEach { (id, label) ->
                            A2MQuickChip(label = label, selected = mtuMode == id, onClick = { mtuMode = id })
                        }
                    }
                    if (mtuMode == "custom") {
                        A2MOutlinedField(
                            value = mtuText,
                            onValueChange = { value -> mtuText = value; value.toIntOrNull()?.let { mtuCustom = it } },
                            placeholder = "1500",
                            number = true,
                        )
                        if (!mtuValid) Text("MTU invalide : utilisez une valeur de 576 à 1500.", color = MaterialTheme.colorScheme.error)
                    }
                    Text("Pile TUN", style = MaterialTheme.typography.labelMedium, color = A2MColors.Muted)
                    A2MSegmented(
                        options = listOf("auto" to "Auto", "gvisor" to "gVisor", "mixed" to "Mixed", "system" to "System"),
                        selectedId = stackMode,
                        onSelect = { stackMode = it },
                    )
                    SettingSwitch(
                        title = "Multiplexage",
                        subtitle = "Active ou désactive le multiplexage des connexions du tunnel.",
                        checked = muxEnabled,
                        onCheckedChange = { muxEnabled = it },
                    )
                    Text("Niveau de journal", style = MaterialTheme.typography.labelMedium, color = A2MColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("auto", "off", "error", "warn", "info", "debug").forEach { level ->
                            A2MQuickChip(label = level, selected = logLevel == level, onClick = { logLevel = level })
                        }
                    }
                }
            }

            A2MSettingsNotice("Les modifications sont validées puis appliquées au prochain rechargement du tunnel. Les secrets ne sont jamais affichés dans les journaux.")
            Text(
                "Les anciennes routes DNS et moteur restent temporairement conservées pour la compatibilité interne, mais ce nouvel écran devient le point d'accès principal.",
                style = MaterialTheme.typography.bodySmall,
                color = A2MColors.Faint,
                modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
            )
        }
    }
}
