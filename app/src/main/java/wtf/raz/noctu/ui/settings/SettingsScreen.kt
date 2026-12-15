package wtf.raz.noctu.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import wtf.raz.noctu.AppContainer
import wtf.raz.noctu.BuildConfig
import wtf.raz.noctu.core.db.BookSourceType
import wtf.raz.noctu.core.prefs.AppPreferences
import wtf.raz.noctu.core.prefs.BundledFont
import wtf.raz.noctu.core.prefs.KoSyncHashMode
import wtf.raz.noctu.core.prefs.TapZonePreset
import wtf.raz.noctu.kosync.KoSyncClient
import wtf.raz.noctu.kosync.KoSyncCoordinator
import wtf.raz.noctu.library.LibraryFilter
import wtf.raz.noctu.library.takePersistableTreePermission
import wtf.raz.noctu.ui.components.ButtonSize
import wtf.raz.noctu.ui.components.ButtonTone
import wtf.raz.noctu.ui.components.NoctuButton
import wtf.raz.noctu.ui.components.NoctuIcons
import wtf.raz.noctu.ui.components.NoctuSheetOverlay
import wtf.raz.noctu.ui.components.NoctuTextField
import wtf.raz.noctu.ui.components.SettingsRow
import wtf.raz.noctu.ui.components.StatusLine
import wtf.raz.noctu.ui.components.SyncBadge
import wtf.raz.noctu.ui.components.SyncBadgeState
import wtf.raz.noctu.ui.components.ToggleRow
import wtf.raz.noctu.ui.theme.NoctuDimens
import wtf.raz.noctu.ui.theme.NoctuTheme
import java.net.URI

/** Settings screen for Sync Server, Library storage, and Reading preferences. */
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val typography = NoctuTheme.typography
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val appPrefs by container.appPreferences.preferences
        .collectAsStateWithLifecycle(initialValue = AppPreferences())
    val visibleBooks by container.libraryRepository.observeBooks(LibraryFilter.ALL, "")
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val linkedCount = visibleBooks.count { it.sourceType == BookSourceType.LINKED }

    var customFonts by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    LaunchedEffect(container) {
        customFonts = withContext(Dispatchers.IO) { container.bookStorage.listCustomFonts() }
    }
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<SyncBadgeState, String>?>(null) }

    var showKoSyncDialog by remember { mutableStateOf(false) }
    var showHashModeDialog by remember { mutableStateOf(false) }
    var showLinkedFolderDialog by remember { mutableStateOf(false) }
    var showFontsDialog by remember { mutableStateOf(false) }
    var showStatusLineDialog by remember { mutableStateOf(false) }
    var showTapZoneDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }

    val linkedFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            scope.launch {
                context.takePersistableTreePermission(treeUri)
                container.appPreferences.update { it.copy(linkedFolderUri = treeUri.toString()) }
                try {
                    container.libraryRepository.scanLinkedFolder(treeUri)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Folder access failures are surfaced on Library open.
                }
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { container.bookStorage.importCustomFont(uri) } }
                customFonts = withContext(Dispatchers.IO) { container.bookStorage.listCustomFonts() }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.ground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = NoctuIcons.ArrowBack,
                    contentDescription = "Back",
                    tint = colors.ink,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = "Settings",
                style = typography.sheetTitle.copy(fontSize = 22.sp),
                color = colors.inkStrong,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = NoctuDimens.space5, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Section 1: Sync server (kosync)
            Column {
                SettingsSectionTitle("Sync server (kosync)")
                val hostLabel = if (appPrefs.koSyncServerUrl.isBlank()) {
                    "Not configured"
                } else {
                    runCatching { URI.create(appPrefs.koSyncServerUrl).host }.getOrNull()
                        ?: appPrefs.koSyncServerUrl
                }
                val defaultBadge = if (appPrefs.koSyncServerUrl.isBlank()) {
                    SyncBadgeState.OFFLINE to "Tap to configure"
                } else {
                    SyncBadgeState.SYNCED to "Configured  ${appPrefs.koSyncDeviceName}"
                }
                val badge = testStatus ?: defaultBadge

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp)
                        .clip(RoundedCornerShape(NoctuDimens.radiusMd))
                        .background(colors.surface)
                        .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusMd))
                        .clickable { showKoSyncDialog = true }
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = hostLabel,
                            style = typography.uiSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                            color = colors.inkStrong,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        SyncBadge(label = badge.second, state = badge.first)
                    }
                    NoctuButton(
                        label = "Test",
                        enabled = !isTesting,
                        onClick = {
                            if (isTesting) return@NoctuButton
                            scope.launch {
                                isTesting = true
                                testStatus = SyncBadgeState.PENDING to "Testing connection…"
                                try {
                                    val result = container.koSyncCoordinator.testConnection()
                                    testStatus = if (result.isSuccess) {
                                        SyncBadgeState.SYNCED to "Connected  ${appPrefs.koSyncDeviceName}"
                                    } else {
                                        SyncBadgeState.CONFLICT to (result.exceptionOrNull()?.message ?: "Auth failed")
                                    }
                                } finally {
                                    isTesting = false
                                }
                            }
                        },
                        tone = ButtonTone.SECONDARY,
                        size = ButtonSize.SM,
                    )
                }

                ToggleRow(
                    title = "Auto-sync progress",
                    subtitle = "Pull on open, push on close",
                    checked = appPrefs.koSyncAutoSync,
                    onCheckedChange = { checked ->
                        scope.launch { container.appPreferences.update { it.copy(koSyncAutoSync = checked) } }
                    },
                )
                ToggleRow(
                    title = "Auto-jump when remote is ahead",
                    subtitle = "Skip banner if another device is further",
                    checked = appPrefs.koSyncAutoJumpRemoteAhead,
                    onCheckedChange = { checked ->
                        scope.launch { container.appPreferences.update { it.copy(koSyncAutoJumpRemoteAhead = checked) } }
                    },
                )
                SettingsRow(
                    title = "Document matching",
                    value = appPrefs.koSyncHashMode.label,
                    onClick = { showHashModeDialog = true },
                    showDivider = false,
                )
            }

            // Section 2: Library & storage
            Column {
                SettingsSectionTitle("Library & storage")
                val folderSummary = if (appPrefs.linkedFolderUri.isNullOrBlank()) {
                    "None"
                } else {
                    "Linked  $linkedCount books"
                }
                SettingsRow(
                    title = "Linked folder",
                    value = folderSummary,
                    onClick = { showLinkedFolderDialog = true },
                )
                SettingsRow(
                    title = "Custom fonts",
                    value = "${customFonts.size} installed",
                    onClick = { showFontsDialog = true },
                    showDivider = false,
                )
            }

            // Section 3: Reading & shortcuts
            Column {
                SettingsSectionTitle("Reading & shortcuts")
                SettingsRow(
                    title = "Status line",
                    value = statusSummary(appPrefs),
                    onClick = { showStatusLineDialog = true },
                )
                SettingsRow(
                    title = "Tap zones",
                    value = appPrefs.tapZonePreset.label,
                    onClick = { showTapZoneDialog = true },
                )
                ToggleRow(
                    title = "Volume keys turn pages",
                    subtitle = "Down for next, up for previous",
                    checked = appPrefs.volumeKeysTurnPages,
                    onCheckedChange = { checked ->
                        scope.launch { container.appPreferences.update { it.copy(volumeKeysTurnPages = checked) } }
                    },
                )
                ToggleRow(
                    title = "Dim images in dark themes",
                    subtitle = "Soften bright figures at night",
                    checked = appPrefs.dimImagesInDarkThemes,
                    onCheckedChange = { checked ->
                        scope.launch { container.appPreferences.update { it.copy(dimImagesInDarkThemes = checked) } }
                    },
                    showDivider = false,
                )
            }

            // Section 4: About
            Column {
                SettingsSectionTitle("About")
                SettingsRow(
                    title = "Version",
                    value = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    onClick = {},
                    showChevron = false,
                )
                SettingsRow(
                    title = "Privacy policy",
                    value = "No data collected",
                    onClick = { showPrivacyDialog = true },
                )
                SettingsRow(
                    title = "Open-source licenses",
                    value = "MIT · OFL · Apache 2.0",
                    onClick = { showLicensesDialog = true },
                    showDivider = false,
                )
            }
        }
    }

    if (showKoSyncDialog) {
        KoSyncConfigDialog(
            initialUrl = appPrefs.koSyncServerUrl,
            initialUser = appPrefs.koSyncUsername,
            initialDevice = appPrefs.koSyncDeviceName,
            onDismiss = { showKoSyncDialog = false },
            onSave = { url, user, rawPass, device ->
                scope.launch {
                    val cleanPass = rawPass.replace("\r", "").replace("\n", "")
                    if (cleanPass.isNotEmpty()) {
                        withContext(Dispatchers.IO) {
                            container.secretStore.putSecret(
                                KoSyncCoordinator.KOSYNC_PASSWORD_MD5_KEY,
                                KoSyncClient.md5Password(cleanPass),
                            )
                        }
                    }
                    container.appPreferences.update {
                        it.copy(
                            koSyncServerUrl = url.trim(),
                            koSyncUsername = user.trim(),
                            koSyncDeviceName = device.trim().ifBlank { it.koSyncDeviceName },
                        )
                    }
                    testStatus = null
                    showKoSyncDialog = false
                }
            },
        )
    }

    if (showHashModeDialog) {
        OptionPickerDialog(
            title = "Document matching",
            options = KoSyncHashMode.entries.map { it to it.label },
            selected = appPrefs.koSyncHashMode,
            onSelect = { mode ->
                scope.launch { container.appPreferences.update { it.copy(koSyncHashMode = mode) } }
                showHashModeDialog = false
            },
            onDismiss = { showHashModeDialog = false },
        )
    }

    if (showTapZoneDialog) {
        OptionPickerDialog(
            title = "Tap zones",
            options = TapZonePreset.entries.map { it to it.label },
            selected = appPrefs.tapZonePreset,
            onSelect = { preset ->
                scope.launch { container.appPreferences.update { it.copy(tapZonePreset = preset) } }
                showTapZoneDialog = false
            },
            onDismiss = { showTapZoneDialog = false },
        )
    }

    if (showLinkedFolderDialog) {
        LinkedFolderDialog(
            linkedUri = appPrefs.linkedFolderUri,
            onPickFolder = {
                showLinkedFolderDialog = false
                linkedFolderPicker.launch(null)
            },
            onRescan = {
                val uriStr = appPrefs.linkedFolderUri
                if (!uriStr.isNullOrBlank()) {
                    scope.launch {
                        try {
                            container.libraryRepository.scanLinkedFolder(Uri.parse(uriStr))
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Exception) {
                            // Handled on Library resume.
                        }
                    }
                }
                showLinkedFolderDialog = false
            },
            onDisconnect = {
                scope.launch {
                    container.appPreferences.update { it.copy(linkedFolderUri = null) }
                    container.libraryRepository.unlinkFolderBooks()
                }
                showLinkedFolderDialog = false
            },
            onDismiss = { showLinkedFolderDialog = false },
        )
    }

    if (showFontsDialog) {
        CustomFontsDialog(
            fonts = customFonts,
            onImport = { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/octet-stream")) },
            onDelete = { file ->
                scope.launch {
                    withContext(Dispatchers.IO) { container.bookStorage.deleteCustomFont(file) }
                    container.layoutPreferences.update { prefs ->
                        if (prefs.font == BundledFont.CUSTOM && prefs.customFontPath == file.absolutePath) {
                            prefs.copy(font = BundledFont.LITERATA, customFontPath = null)
                        } else {
                            prefs
                        }
                    }
                    customFonts = withContext(Dispatchers.IO) { container.bookStorage.listCustomFonts() }
                }
            },
            onDismiss = { showFontsDialog = false },
        )
    }

    if (showStatusLineDialog) {
        StatusLineConfigDialog(
            prefs = appPrefs,
            onUpdate = { transform ->
                scope.launch { container.appPreferences.update(transform) }
            },
            onDismiss = { showStatusLineDialog = false },
        )
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(
            onViewOnline = {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/RazorSiM/noctu/blob/main/PRIVACY.md"),
                )
                runCatching { context.startActivity(intent) }
            },
            onDismiss = { showPrivacyDialog = false },
        )
    }

    if (showLicensesDialog) {
        LicensesDialog(
            onDismiss = { showLicensesDialog = false },
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(
        text = title,
        style = NoctuTheme.typography.uiMeta.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium),
        color = NoctuTheme.colors.inkMuted,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
private fun KoSyncConfigDialog(
    initialUrl: String,
    initialUser: String,
    initialDevice: String,
    onDismiss: () -> Unit,
    onSave: (url: String, user: String, rawPassword: String, device: String) -> Unit,
) {
    val colors = NoctuTheme.colors
    var url by remember { mutableStateOf(initialUrl) }
    var user by remember { mutableStateOf(initialUser) }
    var pass by remember { mutableStateOf("") }
    var device by remember { mutableStateOf(initialDevice) }

    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text("Sync server (kosync)", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            NoctuTextField(url, { url = it }, "https://sync.home.arpa", label = "Server URL")
            NoctuTextField(user, { user = it }, "Username", label = "Username")
            NoctuTextField(
                pass,
                { pass = it },
                "Leave blank to keep current",
                label = "Password",
                isPassword = true,
            )
            NoctuTextField(device, { device = it }, "Pixel 11 Pro XL", label = "Device name")
        }
        Spacer(Modifier.height(18.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            NoctuButton("Cancel", onDismiss, tone = ButtonTone.GHOST, size = ButtonSize.MD)
            Spacer(Modifier.width(8.dp))
            NoctuButton(
                label = "Save",
                onClick = { onSave(url, user, pass, device) },
                tone = ButtonTone.PRIMARY,
                size = ButtonSize.MD,
            )
        }
    }
}

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text(title, style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(8.dp))
        options.forEachIndexed { idx, (value, label) ->
            val isSelected = value == selected
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(value) }
                    .padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = NoctuTheme.typography.uiBase.copy(
                        fontWeight = if (isSelected) FontWeight.Medium else FontWeight.Normal,
                    ),
                    color = if (isSelected) colors.inkStrong else colors.ink,
                )
                if (isSelected) {
                    Icon(
                        imageVector = NoctuIcons.Check,
                        contentDescription = "Selected",
                        tint = colors.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            if (idx < options.lastIndex) {
                HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
            }
        }
    }
}

@Composable
private fun LinkedFolderDialog(
    linkedUri: String?,
    onPickFolder: () -> Unit,
    onRescan: () -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text("Linked folder", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(6.dp))
        Text(
            text = linkedUri ?: "No folder linked yet. Pick a Syncthing or local EPUB folder.",
            style = NoctuTheme.typography.uiMeta.copy(fontSize = 12.sp),
            color = colors.inkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            NoctuButton("Choose folder", onPickFolder, tone = ButtonTone.PRIMARY, modifier = Modifier.fillMaxWidth())
            if (!linkedUri.isNullOrBlank()) {
                NoctuButton("Rescan now", onRescan, tone = ButtonTone.SECONDARY, modifier = Modifier.fillMaxWidth())
                NoctuButton("Unlink folder", onDisconnect, tone = ButtonTone.DANGER, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CustomFontsDialog(
    fonts: List<java.io.File>,
    onImport: () -> Unit,
    onDelete: (java.io.File) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Custom fonts", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
            Text(
                text = "Close",
                style = NoctuTheme.typography.uiSmall,
                color = colors.inkMuted,
                modifier = Modifier.clickable(onClick = onDismiss),
            )
        }
        Spacer(Modifier.height(10.dp))
        if (fonts.isEmpty()) {
            Text(
                text = "No custom fonts installed. Import .ttf or .otf files.",
                style = NoctuTheme.typography.uiSmall,
                color = colors.inkMuted,
            )
        } else {
            fonts.forEachIndexed { idx, file ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(file.name, style = NoctuTheme.typography.uiBase, color = colors.inkStrong)
                    Icon(
                        imageVector = NoctuIcons.Close,
                        contentDescription = "Delete font",
                        tint = colors.inkMuted,
                        modifier = Modifier.size(16.dp).clickable { onDelete(file) },
                    )
                }
                if (idx < fonts.lastIndex) {
                    HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        NoctuButton("Import font", onImport, tone = ButtonTone.PRIMARY, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun StatusLineConfigDialog(
    prefs: AppPreferences,
    onUpdate: ((AppPreferences) -> AppPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Status line", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
            Text(
                text = "Done",
                style = NoctuTheme.typography.uiSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = colors.accent,
                modifier = Modifier.clickable(onClick = onDismiss),
            )
        }
        Spacer(Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(NoctuDimens.radiusSm))
                .background(colors.ground)
                .border(1.dp, colors.border, RoundedCornerShape(NoctuDimens.radiusSm))
                .padding(top = 12.dp),
        ) {
            if (prefs.statusLineVisible) {
                StatusLine(
                    chapterText = buildList {
                        if (prefs.statusShowChapterLeft) add("6 left in ch.")
                        if (prefs.statusShowTimeLeft) add("~5m")
                    }.joinToString(" · "),
                    bookText = if (prefs.statusShowBookProgress) "142 / 380   37%" else "",
                    metaText = buildList {
                        if (prefs.statusShowBattery) add("84%")
                        if (prefs.statusShowClock) add("22:14")
                    }.joinToString("  "),
                    progressFraction = 0.37f,
                    showProgressBar = prefs.statusShowProgressBar,
                )
            } else {
                Text(
                    text = "Status line hidden",
                    style = NoctuTheme.typography.uiMeta,
                    color = colors.inkStatus,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        ToggleRow("Show status line", prefs.statusLineVisible, { v -> onUpdate { it.copy(statusLineVisible = v) } })
        ToggleRow("Chapter pages left", prefs.statusShowChapterLeft, { v -> onUpdate { it.copy(statusShowChapterLeft = v) } })
        ToggleRow("Chapter time left", prefs.statusShowTimeLeft, { v -> onUpdate { it.copy(statusShowTimeLeft = v) } })
        ToggleRow("Book page and percentage", prefs.statusShowBookProgress, { v -> onUpdate { it.copy(statusShowBookProgress = v) } })
        ToggleRow("Battery level", prefs.statusShowBattery, { v -> onUpdate { it.copy(statusShowBattery = v) } })
        ToggleRow("Clock", prefs.statusShowClock, { v -> onUpdate { it.copy(statusShowClock = v) } })
        ToggleRow(
            "Progress hairline",
            prefs.statusShowProgressBar,
            { v -> onUpdate { it.copy(statusShowProgressBar = v) } },
            showDivider = false,
        )
    }
}

private fun statusSummary(prefs: AppPreferences): String {
    if (!prefs.statusLineVisible) return "Hidden"
    return buildList {
        if (prefs.statusShowChapterLeft) add("Ch. left")
        if (prefs.statusShowTimeLeft) add("Time left")
        if (prefs.statusShowBookProgress) add("Page %")
        if (prefs.statusShowBattery) add("Battery")
        if (prefs.statusShowClock) add("Clock")
    }.joinToString(", ").ifEmpty {
        if (prefs.statusShowProgressBar) "Progress bar" else "Minimal"
    }
}

@Composable
private fun PrivacyPolicyDialog(
    onViewOnline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text("Privacy policy", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Noctu is an offline-first reader. It collects, stores, and shares zero personal data, analytics, telemetry, or crash reports.",
                style = NoctuTheme.typography.uiSmall,
                color = colors.ink,
            )
            Text(
                text = "EPUB files, reading progress, bookmarks, and preferences stay on your device. Optional OPDS catalog and kosync credentials are encrypted via Android Keystore.",
                style = NoctuTheme.typography.uiSmall,
                color = colors.inkMuted,
            )
            Text(
                text = "Network requests are made only to OPDS or kosync servers you explicitly configure.",
                style = NoctuTheme.typography.uiSmall,
                color = colors.inkMuted,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            NoctuButton("View online", onViewOnline, tone = ButtonTone.GHOST, size = ButtonSize.MD)
            Spacer(Modifier.width(8.dp))
            NoctuButton("Close", onDismiss, tone = ButtonTone.PRIMARY, size = ButtonSize.MD)
        }
    }
}

@Composable
private fun LicensesDialog(
    onDismiss: () -> Unit,
) {
    val colors = NoctuTheme.colors
    val entries = listOf(
        "Noctu" to "MIT License",
        "Literata, Source Serif 4, DM Sans" to "SIL Open Font License 1.1",
        "AndroidX, Jetpack Compose, Room, WorkManager" to "Apache License 2.0",
        "Kotlin, kotlinx.coroutines, kotlinx.serialization" to "Apache License 2.0",
        "OkHttp" to "Apache License 2.0",
        "Jsoup" to "MIT License",
    )
    NoctuSheetOverlay(onDismiss = onDismiss) {
        Text("Open-source licenses", style = NoctuTheme.typography.sheetTitle, color = colors.inkStrong)
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            entries.forEach { (name, license) ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, style = NoctuTheme.typography.uiSmall.copy(fontWeight = FontWeight.Medium), color = colors.inkStrong)
                    Text(license, style = NoctuTheme.typography.uiMeta, color = colors.inkMuted)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            NoctuButton("Close", onDismiss, tone = ButtonTone.PRIMARY, size = ButtonSize.MD)
        }
    }
}
