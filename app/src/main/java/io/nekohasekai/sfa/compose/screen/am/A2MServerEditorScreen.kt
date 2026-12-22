package io.nekohasekai.sfa.compose.screen.am

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.sfa.compose.topbar.LocalScaffoldPadding
import io.nekohasekai.sfa.dams.importer.ClipboardImporter
import io.nekohasekai.sfa.dams.importer.Importer
import io.nekohasekai.sfa.dams.importer.ServerDraft
import io.nekohasekai.sfa.dams.importer.ServerDrafts
import io.nekohasekai.sfa.database.ProfileManager
import io.nekohasekai.sfa.database.TypedProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Éditeur de serveur « en mode texte ».
 *
 * Saisie de champs lisibles (nom, adresse, port, UUID, TLS, transport) puis
 * génération de la configuration sing-box ; l'utilisateur n'a pas à écrire
 * de JSON. Un aperçu du JSON produit reste disponible à la demande.
 *
 * [profileId] null crée un nouveau serveur local, sinon le profil existant est
 * prérempli (profils locaux uniquement).
 */
@Composable
fun A2MServerEditorScreen(
    profileId: Long?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scaffoldPadding = LocalScaffoldPadding.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val importer = remember { ClipboardImporter(context) }

    var draft by remember { mutableStateOf(ServerDraft()) }
    var portText by remember { mutableStateOf("443") }
    var alterIdText by remember { mutableStateOf("0") }
    var loading by remember { mutableStateOf(profileId != null) }
    var isRemote by remember { mutableStateOf(false) }
    var isEditable by remember { mutableStateOf(true) }
    var formSupported by remember { mutableStateOf(true) }
    var rawConfig by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showPreview by remember { mutableStateOf(false) }
    var showExamples by remember { mutableStateOf(false) }

    fun applyDraft(next: ServerDraft) {
        draft = next
        portText = next.port.toString()
        alterIdText = next.alterId.toString()
    }

    LaunchedEffect(profileId) {
        if (profileId == null) {
            applyDraft(draft.copy(name = ""))
            isEditable = true
            formSupported = true
            rawConfig = ""
            loading = false
            return@LaunchedEffect
        }
        val loaded =
            withContext(Dispatchers.IO) {
                val profile = ProfileManager.get(profileId)
                if (profile == null) {
                    null
                } else {
                    val remote = profile.typed.type != TypedProfile.Type.Local
                    val content =
                        if (remote) "" else runCatching { File(profile.typed.path).readText() }.getOrDefault("")
                    Triple(profile.name, remote, content)
                }
            }
        if (loaded == null) {
            message = "Profil introuvable."
        } else {
            val (name, remote, content) = loaded
            isRemote = remote
            rawConfig = content
            val parsed = if (remote) null else ServerDrafts.fromConfig(content)
            isEditable = !remote
            formSupported = parsed != null
            applyDraft((parsed ?: ServerDraft()).copy(name = name))
            if (remote) {
                message = "Profil d'abonnement : la configuration vient du serveur distant."
            } else if (parsed == null) {
                message = "Ce protocole n'a pas encore de formulaire dédié. La configuration complète est conservée et modifiable ci-dessous."
            }
        }
        loading = false
    }

    val securityOptions =
        when (draft.protocol) {
            Importer.Protocol.VLESS -> listOf("none", "tls", "reality")
            Importer.Protocol.TROJAN -> listOf("tls", "reality")
            Importer.Protocol.SHADOWSOCKS, Importer.Protocol.SSH -> listOf("none")
            Importer.Protocol.HYSTERIA2, Importer.Protocol.TUIC -> listOf("tls")
            Importer.Protocol.VMESS -> listOf("none", "tls")
        }
    val preview =
        if (showPreview) {
            if (!formSupported) {
                rawConfig
            } else {
                runCatching { ServerDrafts.buildConfig(draft) }.getOrElse { "Configuration incomplète : ${it.message}" }
            }
        } else {
            ""
        }

    Column(
        modifier =
        modifier
            .fillMaxSize()
            .background(A2MColors.BackgroundBrush)
            .padding(scaffoldPadding)
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ── En-tête ──
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable(onClick = onBack),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Retour",
                    tint = A2MColors.Accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Serveurs",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = A2MColors.Accent,
                )
            }
            Text(
                text = if (profileId == null) "Créer un serveur" else "Modifier le serveur",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = A2MColors.Text,
            )
            Text(
                text = "Saisie guidée, sans écrire de JSON",
                style = MaterialTheme.typography.bodyMedium,
                color = A2MColors.Muted,
            )
        }

        if (loading) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }

        if (!formSupported && !isRemote) {
            A2MEditorCard(title = "Configuration conservée") {
                Text(
                    text = "Tous les champs originaux restent présents. Modifie le JSON complet puis enregistre : la validation du moteur sera exécutée avant la sauvegarde.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = A2MColors.Muted,
                )
                Text(
                    text = "Les secrets ne sont pas écrits dans les journaux.",
                    style = MaterialTheme.typography.bodySmall,
                    color = A2MColors.Text,
                )
                OutlinedTextField(
                    value = rawConfig,
                    onValueChange = { rawConfig = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Configuration JSON complète") },
                    minLines = 12,
                    maxLines = 24,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        }

        if (formSupported || profileId == null) {
        // ── Protocole ──
        A2MEditorCard(title = "Protocole") {
            A2MChipRow(
                options =
                    listOf(
                        Importer.Protocol.VLESS.key to "VLESS",
                        Importer.Protocol.VMESS.key to "VMess",
                        Importer.Protocol.TROJAN.key to "Trojan",
                        Importer.Protocol.SSH.key to "SSH",
                        Importer.Protocol.SHADOWSOCKS.key to "Shadowsocks",
                        Importer.Protocol.HYSTERIA2.key to "Hysteria2",
                        Importer.Protocol.TUIC.key to "TUIC",
                    ),
                selected = draft.protocol.key,
                onSelect = { key ->
                    val protocol =
                        when (key) {
                            Importer.Protocol.VMESS.key -> Importer.Protocol.VMESS
                            Importer.Protocol.TROJAN.key -> Importer.Protocol.TROJAN
                            Importer.Protocol.SSH.key -> Importer.Protocol.SSH
                            Importer.Protocol.SHADOWSOCKS.key -> Importer.Protocol.SHADOWSOCKS
                            Importer.Protocol.HYSTERIA2.key -> Importer.Protocol.HYSTERIA2
                            Importer.Protocol.TUIC.key -> Importer.Protocol.TUIC
                            else -> Importer.Protocol.VLESS
                        }
                    val security =
                        when {
                            protocol in setOf(Importer.Protocol.TROJAN, Importer.Protocol.HYSTERIA2, Importer.Protocol.TUIC) -> "tls"
                            protocol in setOf(Importer.Protocol.SHADOWSOCKS, Importer.Protocol.SSH) -> "none"
                            else -> draft.security
                        }
                    applyDraft(draft.copy(protocol = protocol, security = security))
                    message = null
                },
            )
        }

        // ── Identité du serveur ──
        A2MEditorCard(title = "Serveur") {
            A2MText(
                label = "Nom (facultatif)",
                value = draft.name,
                onValueChange = { draft = draft.copy(name = it) },
                placeholder = "Mon serveur",
            )
            A2MText(
                label = "Adresse",
                value = draft.host,
                onValueChange = { draft = draft.copy(host = it) },
                placeholder = "exemple.com",
            )
            A2MText(
                label = "Port",
                value = portText,
                onValueChange = { text ->
                    portText = text.filter { it.isDigit() }.take(5)
                    portText.toIntOrNull()?.let { draft = draft.copy(port = it) }
                },
                placeholder = "443",
                keyboardType = KeyboardType.Number,
            )
            A2MText(
                label = draft.identityLabel,
                value = draft.identity,
                onValueChange = { draft = draft.copy(identity = it) },
                placeholder =
                    if (draft.protocol == Importer.Protocol.TROJAN) {
                        "mot de passe"
                    } else {
                        "00000000-0000-0000-0000-000000000000"
                    },
                secret = true,
            )
                    if (draft.protocol == Importer.Protocol.SSH) {
                A2MText(
                    label = "Utilisateur SSH",
                    value = draft.sshUser,
                    onValueChange = { draft = draft.copy(sshUser = it) },
                    placeholder = "tunnel",
                )
                A2MText(
                    label = "Clé d'hôte SSH (clé publique) ",
                    value = draft.sshHostKey,
                    onValueChange = { draft = draft.copy(sshHostKey = it) },
                    placeholder = "ssh-ed25519 AAAA...",
                )
                A2MText(
                    label = "Clé privée SSH (facultatif)",
                    value = draft.sshPrivateKey,
                    onValueChange = { draft = draft.copy(sshPrivateKey = it) },
                    placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----",
                    secret = true,
                )
                A2MText(
                    label = "Passphrase de clé (facultatif)",
                    value = draft.sshPrivateKeyPassphrase,
                    onValueChange = { draft = draft.copy(sshPrivateKeyPassphrase = it) },
                    secret = true,
                        )
                    }
            if (draft.protocol == Importer.Protocol.SHADOWSOCKS) {
                A2MText(
                    label = "Méthode de chiffrement",
                    value = draft.shadowsocksMethod,
                    onValueChange = { draft = draft.copy(shadowsocksMethod = it) },
                    placeholder = "aes-256-gcm",
                )
                A2MText(
                    label = "Plugin (facultatif)",
                    value = draft.shadowsocksPlugin,
                    onValueChange = { draft = draft.copy(shadowsocksPlugin = it) },
                    placeholder = "obfs-local ou v2ray-plugin",
                )
                A2MText(
                    label = "Options du plugin (facultatif)",
                    value = draft.shadowsocksPluginOptions,
                    onValueChange = { draft = draft.copy(shadowsocksPluginOptions = it) },
                    placeholder = "obfs=http;obfs-host=example.com",
                )
            }
            if (draft.protocol == Importer.Protocol.HYSTERIA2) {
                A2MText(
                    label = "Obfuscation (facultatif)",
                    value = draft.hysteriaObfs,
                    onValueChange = { draft = draft.copy(hysteriaObfs = it) },
                    placeholder = "salamander ou gecko",
                )
                if (draft.hysteriaObfs.isNotBlank()) {
                    A2MText(
                        label = "Mot de passe d'obfuscation",
                        value = draft.hysteriaObfsPassword,
                        onValueChange = { draft = draft.copy(hysteriaObfsPassword = it) },
                        secret = true,
                    )
                }
            }
            if (draft.protocol == Importer.Protocol.TUIC) {
                A2MText(
                    label = "Mot de passe TUIC",
                    value = draft.tuicPassword,
                    onValueChange = { draft = draft.copy(tuicPassword = it) },
                    secret = true,
                )
                A2MText(
                    label = "Contrôle de congestion",
                    value = draft.tuicCongestionControl,
                    onValueChange = { draft = draft.copy(tuicCongestionControl = it) },
                    placeholder = "bbr",
                )
                A2MText(
                    label = "Relais UDP",
                    value = draft.tuicRelayMode,
                    onValueChange = { draft = draft.copy(tuicRelayMode = it) },
                    placeholder = "native ou quic",
                )
            }
        }

        // ── Sécurité ──
        if (draft.protocol in setOf(Importer.Protocol.VLESS, Importer.Protocol.VMESS, Importer.Protocol.TROJAN)) A2MEditorCard(title = "Sécurité") {
            A2MChipRow(
                options = securityOptions.map { it to it.uppercase() },
                selected = draft.security,
                onSelect = { value ->
                    draft = draft.copy(security = value)
                    message = null
                },
            )
            if (draft.security != "none") {
                A2MText(
                    label = "SNI / nom du serveur (facultatif)",
                    value = draft.sni,
                    onValueChange = { draft = draft.copy(sni = it) },
                    placeholder = draft.host.ifBlank { "exemple.com" },
                )
                A2MText(
                    label = "ALPN (séparé par des virgules, facultatif)",
                    value = draft.alpn,
                    onValueChange = { draft = draft.copy(alpn = it) },
                    placeholder = "h2,http/1.1",
                )
                A2MText(
                    label = "Empreinte uTLS (facultatif)",
                    value = draft.fingerprint,
                    onValueChange = { draft = draft.copy(fingerprint = it) },
                    placeholder = "chrome",
                )
                A2MToggle(
                    label = "Accepter les certificats non valides",
                    checked = draft.allowInsecure,
                    onCheckedChange = { draft = draft.copy(allowInsecure = it) },
                )
            }
            if (draft.security == "reality") {
                A2MText(
                    label = "Clé publique REALITY",
                    value = draft.realityPublicKey,
                    onValueChange = { draft = draft.copy(realityPublicKey = it) },
                    placeholder = "clé publique",
                )
                A2MText(
                    label = "Short ID REALITY (facultatif)",
                    value = draft.realityShortId,
                    onValueChange = { draft = draft.copy(realityShortId = it) },
                    placeholder = "0123abcd",
                )
            }
            if (draft.protocol == Importer.Protocol.VMESS) {
                A2MChipRow(
                    options = Importer.vmessSecurityOptions.map { security ->
                        security to
                            when (security) {
                                "auto" -> "Auto"
                                "none" -> "Aucun"
                                "zero" -> "Zero"
                                "aes-128-cfb" -> "AES-128-CFB"
                                "aes-128-gcm" -> "AES-128-GCM"
                                "chacha20-poly1305" -> "ChaCha20"
                                else -> security
                            }
                    },
                    selected = draft.vmessSecurity,
                    onSelect = { draft = draft.copy(vmessSecurity = it) },
                    scrollable = true,
                )
                A2MText(
                    label = "Alter ID",
                    value = alterIdText,
                    onValueChange = { text ->
                        alterIdText = text.filter { it.isDigit() }.take(3)
                        draft = draft.copy(alterId = alterIdText.toIntOrNull() ?: 0)
                    },
                    placeholder = "0",
                    keyboardType = KeyboardType.Number,
                )
                Text(
                    text = "Options avancées VMess",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = A2MColors.Text,
                )
                A2MChipRow(
                    options = listOf("" to "Défaut") + Importer.vmessPacketEncodingOptions.map { it to it },
                    selected = draft.vmessPacketEncoding,
                    onSelect = { draft = draft.copy(vmessPacketEncoding = it) },
                    scrollable = true,
                )
                A2MToggle(
                    label = "Global padding",
                    checked = draft.vmessGlobalPadding,
                    onCheckedChange = { draft = draft.copy(vmessGlobalPadding = it) },
                )
                A2MToggle(
                    label = "Longueur authentifiée",
                    checked = draft.vmessAuthenticatedLength,
                    onCheckedChange = { draft = draft.copy(vmessAuthenticatedLength = it) },
                )
            }
        }
        if (draft.protocol in setOf(Importer.Protocol.HYSTERIA2, Importer.Protocol.TUIC)) {
            A2MEditorCard(title = "Sécurité et transport") {
                Text(
                    text = "TLS et QUIC sont obligatoires pour ce protocole. Les paramètres sont générés automatiquement.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = A2MColors.Muted,
                )
            }
        }

        // ── Transport ──
        if (draft.protocol in setOf(Importer.Protocol.VLESS, Importer.Protocol.VMESS, Importer.Protocol.TROJAN)) A2MEditorCard(title = "Transport") {
            A2MChipRow(
                options =
                    listOf(
                        "tcp" to "TCP",
                        "ws" to "WebSocket",
                        "grpc" to "gRPC",
                        "httpupgrade" to "HTTPUpgrade",
                        "http" to "HTTP",
                    ),
                selected = draft.transport,
                onSelect = { draft = draft.copy(transport = it) },
                scrollable = true,
            )
            when (draft.transport) {
                "ws", "httpupgrade", "http" -> {
                    A2MText(
                        label = "Chemin",
                        value = draft.path,
                        onValueChange = { draft = draft.copy(path = it) },
                        placeholder = "/ws",
                    )
                    A2MText(
                        label = "En-tête Host (facultatif)",
                        value = draft.hostHeader,
                        onValueChange = { draft = draft.copy(hostHeader = it) },
                        placeholder = draft.host.ifBlank { "exemple.com" },
                    )
                }
                "grpc" -> {
                    A2MText(
                        label = "Nom du service gRPC",
                        value = draft.serviceName,
                        onValueChange = { draft = draft.copy(serviceName = it) },
                        placeholder = "grpc",
                    )
                }
            }
            if (draft.transport == "tcp" && draft.protocol == Importer.Protocol.VLESS) {
                A2MText(
                    label = "Flow (facultatif)",
                    value = draft.flow,
                    onValueChange = { draft = draft.copy(flow = it) },
                    placeholder = "xtls-rprx-vision",
                )
            }
            if (draft.transport == "http" && draft.security == "none") {
                Text(
                    text = "Le transport HTTP nécessite TLS : choisissez « TLS » ou « REALITY ».",
                    style = MaterialTheme.typography.bodySmall,
                    color = A2MColors.Amber,
                )
            }
        }

        }

        // ── Actions ──
        OutlinedButton(
            onClick = {
                if (saving || isRemote || !isEditable) return@OutlinedButton
                val config = if (formSupported) {
                    try {
                        ServerDrafts.buildConfig(draft)
                    } catch (e: Exception) {
                        message = e.message ?: "Configuration incomplète."
                        return@OutlinedButton
                    }
                } else {
                    rawConfig.trim().takeIf { it.isNotBlank() } ?: run {
                        message = "Configuration JSON vide."
                        return@OutlinedButton
                    }
                }
                scope.launch {
                    saving = true
                    message = null
                    try {
                        withContext(Dispatchers.IO) {
                            Libbox.checkConfig(config)
                            importer.saveLocalProfile(
                                profileId = profileId,
                                name = draft.name.trim(),
                                config = config,
                            )
                        }
                        onSaved()
                    } catch (e: Exception) {
                        message = "Enregistrement impossible : ${e.message ?: "erreur inconnue"}"
                    } finally {
                        saving = false
                    }
                }
            },
            enabled = !saving && !isRemote && isEditable,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = if (saving) "Enregistrement…" else "Enregistrer le serveur")
        }

        if (profileId == null) {
            TextButton(
                onClick = { showExamples = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "Charger un exemple")
            }
        }

        OutlinedButton(
            onClick = { showPreview = !showPreview },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Filled.Code,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(text = if (showPreview) "  Masquer le JSON" else "  Aperçu du JSON")
        }

        if (showPreview) {
            Column(
                modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(A2MShapes.card)
                    .background(A2MColors.Tile)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Configuration générée",
                        style = MaterialTheme.typography.labelLarge,
                        color = A2MColors.Muted,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Copier",
                        style = MaterialTheme.typography.labelLarge,
                        color = A2MColors.Accent,
                        modifier = Modifier.clickable { clipboard.setText(AnnotatedString(preview)) },
                    )
                }
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = A2MColors.Text,
                )
            }
        }

        message?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = if (it.startsWith("Enregistrement impossible")) A2MColors.Danger else A2MColors.Muted,
            )
        }

        Text(
            text =
                "Les champs restent sur le téléphone. Les secrets (UUID, mot de passe, " +
                    "clé REALITY) ne sont jamais journalisés.",
            style = MaterialTheme.typography.bodySmall,
            color = A2MColors.Faint,
        )
    }

    if (showExamples) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showExamples = false },
            title = { Text("Exemples de configuration") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Remplacez l'adresse, l'UUID et les clés par vos valeurs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = A2MColors.Muted,
                    )
                    ServerDrafts.examples.forEach { (label, example) ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = A2MColors.Accent,
                            modifier =
                            Modifier.clickable {
                                applyDraft(example)
                                showExamples = false
                                message = null
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExamples = false }) {
                    Text(text = "Fermer")
                }
            },
        )
    }
}

@Composable
private fun A2MEditorCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        modifier =
        Modifier
            .fillMaxWidth()
            .clip(A2MShapes.card)
            .background(A2MColors.CardBrush)
            .border(1.dp, A2MColors.CardBorder, A2MShapes.card)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = A2MColors.Text,
        )
        content()
    }
}

@Composable
private fun A2MText(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    secret: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun A2MChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    scrollable: Boolean = false,
) {
    Row(
        modifier =
        Modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (key, label) ->
            val active = selected == key
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = if (active) A2MColors.Accent else A2MColors.Muted,
                modifier =
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) A2MColors.Tile else androidx.compose.ui.graphics.Color.Transparent)
                    .border(
                        1.dp,
                        if (active) A2MColors.CardBorderSelected else A2MColors.CardBorder,
                        RoundedCornerShape(999.dp),
                    )
                    .clickable { onSelect(key) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun A2MToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = A2MColors.Text,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
