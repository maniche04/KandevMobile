package ca.mslab.forge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.mslab.forge.BuildConfig
import ca.mslab.forge.data.AppUpdates
import ca.mslab.forge.ui.theme.*
import kotlinx.coroutines.launch

/** Compact entry row in main Settings that navigates to the dedicated Appearance screen. */
@Composable
internal fun AppearanceSummaryRow(onOpen: () -> Unit) {
    val appearance = Appearance.get(LocalContext.current)
    val mode by appearance.mode.collectAsStateWithLifecycle()
    val palette by appearance.palette.collectAsStateWithLifecycle()
    val backdrop by appearance.backdrop.collectAsStateWithLifecycle()
    val face by appearance.bodyFace.collectAsStateWithLifecycle()
    SettingsCard {
        SettingsRow(
            icon = Icons.Rounded.Palette,
            title = "Appearance & Aura",
            detail = "${palette.label} · ${backdrop.label} · ${mode.label} · ${face.label}",
            ok = true,
            onClick = onOpen,
        )
    }
}

/**
 * Full Hermes-inspired Appearance screen tailored for Forge:
 * live interactive preview, CIELAB palettes, Light/Dark/System diagonal bar,
 * procedural Forge backdrops, prismatic composer edge, typeface & serif replies,
 * 2%-step App & Reply size steppers, density, and reading layout.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appearance = remember(context) { Appearance.get(context) }
    val haptics = rememberForgeHaptics()
    val mode by appearance.mode.collectAsStateWithLifecycle()
    val palette by appearance.palette.collectAsStateWithLifecycle()
    val backdrop by appearance.backdrop.collectAsStateWithLifecycle()
    val spectrumRim by appearance.spectrumRim.collectAsStateWithLifecycle()
    val face by appearance.bodyFace.collectAsStateWithLifecycle()
    val serifReplies by appearance.serifReplies.collectAsStateWithLifecycle()
    val textSize by appearance.textSize.collectAsStateWithLifecycle()
    val replySize by appearance.replySize.collectAsStateWithLifecycle()
    val density by appearance.density.collectAsStateWithLifecycle()
    val readingLayout by appearance.readingLayout.collectAsStateWithLifecycle()
    var pickingFace by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        ForgeTopBar("Appearance", onBack = onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "preview") { AppearanceLivePreview(face) }

            item(key = "l-colour") { SectionLabel("Colour") }
            item(key = "palettes") {
                PaletteChoiceGrid(selected = palette) {
                    haptics.tick()
                    appearance.choosePalette(it)
                }
            }
            item(key = "mode") {
                val modes = ThemeMode.entries
                DiagonalSegmentBar(
                    options = modes.map { it.label },
                    selected = modes.indexOf(mode),
                    onSelect = { i -> haptics.tick(); appearance.choose(modes[i]) },
                    height = 42.dp,
                )
            }

            item(key = "l-aura") { SectionLabel("Backdrop & Aura") }
            item(key = "backdrop") {
                SettingsCard {
                    // Preview only the selection so opening Settings needn't decode every full-size engraving.
                    ForgeBackdrop(Modifier.height(132.dp).clip(AuraShapes.panel), style = backdrop) {}
                    if (backdrop.drawable == null && backdrop != ForgeBackdropStyle.Clean) {
                        Text("Edge artwork strength", style = MaterialTheme.typography.labelLarge)
                        DiagonalSegmentBar(
                            options = BackdropStrength.entries.map { it.name },
                            selected = ForgeTheme.state.backdropStrength.ordinal,
                            onSelect = { i -> haptics.tick(); appearance.chooseBackdropStrength(BackdropStrength.entries[i]) },
                            height = 48.dp,
                        )
                    }
                    ForgeBackdropStyle.entries.chunked(2).forEach { pair ->
                        DiagonalSegmentBar(
                            options = pair.map { it.label },
                            selected = pair.indexOf(backdrop),
                            onSelect = { i -> haptics.tick(); appearance.chooseBackdrop(pair[i]) },
                            height = 48.dp,
                        )
                    }
                    Text(
                        backdrop.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    AuraHairline()
                    AppearanceSwitchRow(
                        title = "Prismatic composer edge",
                        detail = "Razor-thin animated chromatic rim along the chat input bar",
                        checked = spectrumRim,
                        onToggle = { haptics.toggle(it); appearance.setSpectrumRim(it) },
                    )
                }
            }

            item(key = "l-text") { SectionLabel("Typography") }
            item(key = "text-card") {
                SettingsCard {
                    SettingsRow(
                        icon = Icons.Rounded.TextFields,
                        title = "Typeface",
                        detail = "${face.label} — ${face.detail}",
                        onClick = { haptics.press(); pickingFace = true },
                    )
                    AuraHairline()
                    AppearanceSwitchRow(
                        title = "Serif agent replies",
                        detail = "Use Source Serif 4 for replies regardless of the app typeface",
                        checked = serifReplies,
                        onToggle = { haptics.toggle(it); appearance.setSerifReplies(it) },
                    )
                    AuraHairline()
                    SizeStepperRow(
                        title = "App text",
                        detail = "Headings, lists and controls",
                        size = textSize,
                        onChange = { haptics.tick(); appearance.setTextSize(it) },
                    )
                    AuraHairline()
                    SizeStepperRow(
                        title = "Agent replies",
                        detail = "Layered on top of app text",
                        size = replySize,
                        onChange = { haptics.tick(); appearance.setReplySize(it) },
                    )
                    val sysScale = LocalConfiguration.current.fontScale
                    Text(
                        "Both layer over Android's font scale (now ${"%.2f".format(sysScale)}×), in 2% steps.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "l-layout") { SectionLabel("Layout") }
            item(key = "layout-card") {
                SettingsCard {
                    Text("List density", style = MaterialTheme.typography.titleSmall)
                    val modes = ForgeDensity.entries
                    DiagonalSegmentBar(
                        options = modes.map { it.label },
                        selected = modes.indexOf(density),
                        onSelect = { i -> haptics.tick(); appearance.chooseDensity(modes[i]) },
                        height = 40.dp,
                    )
                    AuraHairline()
                    AppearanceSwitchRow(
                        title = "Reading layout",
                        detail = "Airier line height and narrower reading measure on wide screens",
                        checked = readingLayout,
                        onToggle = { haptics.toggle(it); appearance.setReadingLayout(it) },
                    )
                }
            }
        }
    }

    if (pickingFace) {
        ModalBottomSheet(onDismissRequest = { pickingFace = false }, shape = AuraShapes.sheet) {
            LazyColumn(
                Modifier.fillMaxWidth().selectableGroup(),
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                item {
                    Text(
                        "Typeface",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                items(ForgeBodyFace.entries, key = { it.name }) { option ->
                    val chosen = option == face
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .selectable(chosen, role = Role.RadioButton) {
                                haptics.tick()
                                appearance.chooseBodyFace(option)
                                pickingFace = false
                            }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(option.label, style = MaterialTheme.typography.titleSmall, fontFamily = option.family)
                            Text("Agent 01 · Review PR #128 · 3 files", style = MaterialTheme.typography.bodyMedium, fontFamily = option.family, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (chosen) Icon(Icons.Rounded.Check, "Selected", tint = MaterialTheme.colorScheme.primary)
                    }
                }
                item {
                    Text(
                        "Sora applies to headings and body text. Other faces pair with Space Grotesk headings.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

/** Live architectural preview reflecting every appearance toggle in real time. */
@Composable
private fun AppearanceLivePreview(face: ForgeBodyFace) {
    val scheme = MaterialTheme.colorScheme
    val status = ForgeTheme.status
    Box(
        Modifier
            .fillMaxWidth()
            .height(172.dp)
            .clip(AuraShapes.panel)
            .border(0.75.dp, scheme.outlineVariant, AuraShapes.panel),
    ) {
        ForgeBackdrop(chatVeil = false) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgentBadge(profileId = null, agentName = "Claude", size = 26.dp)
                    Column(Modifier.weight(1f)) {
                        Text("Refactor API transport", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("forge-android · ⎇ feat/aura", style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant)
                    }
                    StatusPill(StateVisual("Running", Icons.Rounded.PlayCircle, status.info, status.infoContainer, active = true))
                }
                VeiledPanel(
                    modifier = Modifier.fillMaxWidth(),
                    shape = AuraShapes.panel,
                    containerColor = ForgeTheme.reply.copy(alpha = 0.88f),
                    leftAccent = scheme.primary,
                ) {
                    Text(
                        "All 42 unit checks passed. Ready to merge PR #128.",
                        style = ForgeTheme.replyText,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    PrismaticSpectrumEdge(active = true, height = 2.dp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Tag("+184 −42", mono = true)
                        Text("${face.label} · ${ForgeTheme.state.palette.label}", style = ForgeTheme.mono.meta, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteChoiceGrid(selected: ForgePalette, onPick: (ForgePalette) -> Unit) {
    val isDark = ForgeTheme.isDark
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ForgePalette.entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { pal ->
                    val isChosen = pal == selected
                    val roles = remember(pal, isDark) { ForgeRoleMap.roles(pal, isDark) }
                    VeiledPanel(
                        modifier = Modifier.weight(1f),
                        shape = AuraShapes.action,
                        containerColor = Color(roles.surfaceContainer).copy(alpha = 0.94f),
                        borderColor = if (isChosen) MaterialTheme.colorScheme.primary else Color(roles.outlineVariant),
                        leftAccent = if (isChosen) Color(roles.primary) else null,
                        onClick = { onPick(pal) },
                    ) {
                        Column(Modifier.padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(12.dp).clip(CircleShape).background(Color(roles.primary)))
                                Box(Modifier.size(10.dp).clip(CircleShape).background(Color(roles.surfaceHighest)))
                                Spacer(Modifier.weight(1f))
                                if (isChosen) Icon(Icons.Rounded.Check, "Selected", Modifier.size(16.dp), tint = Color(roles.primary))
                            }
                            Text(pal.label, style = MaterialTheme.typography.titleSmall, color = Color(roles.onSurface), maxLines = 1)
                            Text(pal.tagline, style = MaterialTheme.typography.labelSmall, color = Color(roles.onSurfaceVariant), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSwitchRow(title: String, detail: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onToggle(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}

@Composable
private fun SizeStepperRow(title: String, detail: String, size: ForgeTextSize, onChange: (ForgeTextSize) -> Unit) {
    val canDown = size.percent > ForgeTextSize.MIN
    val canUp = size.percent < ForgeTextSize.MAX
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepButton("−", enabled = canDown) { onChange(ForgeTextSize.of(size.percent - ForgeTextSize.STEP)) }
            Text(
                size.label,
                style = ForgeTheme.mono.chip,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(min = 44.dp),
            )
            StepButton("+", enabled = canUp) { onChange(ForgeTextSize.of(size.percent + ForgeTextSize.STEP)) }
        }
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(36.dp)
            .clip(AuraShapes.chip)
            .background(scheme.surfaceContainerHigh.copy(alpha = if (enabled) 0.92f else 0.4f))
            .border(0.75.dp, scheme.outlineVariant, AuraShapes.chip)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface.copy(alpha = if (enabled) 1f else 0.35f))
    }
}

/** This app's own updates, published with `scripts/publish-apk.sh`: check, download, verify, install. */
@Composable
internal fun AppUpdateRow() {
    val context = LocalContext.current
    val updates = remember { AppUpdates(context) }
    val scope = rememberCoroutineScope()
    var address by rememberSaveable { mutableStateOf(updates.address) }
    var editing by rememberSaveable { mutableStateOf(updates.address.isBlank()) }
    var release by remember { mutableStateOf<AppUpdates.Release?>(null) }
    var line by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val current = "${BuildConfig.VERSION_NAME} (${updates.installedCode})"
    fun check() {
        if (updates.address.isBlank()) { line = "Set the download directory to check for updates"; return }
        busy = true; release = null; line = "Checking…"
        scope.launch {
            runCatching { updates.check() }
                .onSuccess { r ->
                    release = r
                    line = if (r != null) "${r.versionName} is ready" + r.notes.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                        else "$current · up to date"
                }
                .onFailure { line = "$current · couldn't check: ${it.message ?: "no answer"}" }
            busy = false
        }
    }
    fun install(r: AppUpdates.Release) {
        if (!updates.canInstall()) { line = "Allow Forge to install apps, then tap Install again"; updates.openInstallPermission(); return }
        busy = true
        scope.launch {
            runCatching { updates.download(r) { p -> line = "Downloading ${r.versionName}… ${(p * 100).toInt()}%" } }
                .onSuccess { line = "Verified · opening the installer"; updates.install(it) }
                .onFailure { line = it.message ?: "Couldn't download it" }
            busy = false
        }
    }
    LaunchedEffect(Unit) { check() }
    SettingsRow(
        Icons.Rounded.SystemUpdate,
        if (release != null) "Update available" else "App updates",
        line.ifBlank { current },
        ok = release != null,
    ) {
        when {
            busy -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            release != null -> ForgeTonalButton("Install", onClick = { install(release!!) })
            else -> TextButton(onClick = ::check) { Text("Check") }
        }
    }
    if (editing) {
        OutlinedTextField(
            address, { address = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Update directory") },
            leadingIcon = { Icon(Icons.Rounded.Download, null) }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = ForgeCodeFont),
            shape = AuraShapes.panel,
            supportingText = { Text("A GitHub …/releases/latest/download/ address, or where publish-apk.sh copies the APK and ${context.packageName}.json") },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ForgePrimaryButton("Save", enabled = !busy, onClick = {
                val ok = address.isBlank() || runCatching { AppUpdates.directory(address) }
                    .onFailure { line = it.message.orEmpty() }.isSuccess
                if (ok) { updates.address = address; editing = address.isBlank(); check() }
            })
            if (updates.address.isNotBlank()) TextButton(onClick = { address = updates.address; editing = false }) { Text("Cancel") }
        }
    } else TextButton(onClick = { editing = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(updates.address.removeSuffix("/"), style = MaterialTheme.typography.bodySmall, fontFamily = ForgeCodeFont, maxLines = 1)
    }
}
