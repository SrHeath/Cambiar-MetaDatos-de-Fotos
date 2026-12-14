package com.fechafoto.app.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SdStorage
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.fechafoto.app.model.BatchDateMode
import com.fechafoto.app.model.DestinationFolder
import com.fechafoto.app.model.SavePhotoResult
import com.fechafoto.app.model.SelectedPhoto
import com.fechafoto.app.model.SequentialStep
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val spanishLocale: Locale = Locale.Builder().setLanguage("es").build()
private val displayFullDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE, d MMM yyyy", spanishLocale)
private val displayTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", spanishLocale)
private val displayDateTimeShortFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", spanishLocale)
private val displayDateTimeFullFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", spanishLocale)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainScreenViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var pendingAppend by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshEnvironment()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val singlePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onPhotosPicked(listOf(uri), append = pendingAppend)
        }
    }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.onPhotosPicked(uris, append = pendingAppend)
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.onCustomFolderPicked(treeUri)
        }
    }

    val legacyWritePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.saveCopies()
        } else {
            viewModel.showMessage("Se necesita permiso de almacenamiento para guardar las copias.")
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeMessage()
        }
    }

    val openAllFilesPermissionSettings: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { context.startActivity(appIntent) }.onFailure {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }.onFailure {
                    viewModel.showMessage("Abre Ajustes > Aplicaciones > MetaFoto para habilitar acceso a archivos.")
                }
            }
        }
    }

    val launchSinglePicker: (Boolean) -> Unit = { append ->
        pendingAppend = append
        singlePhotoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val launchMultiPicker: (Boolean) -> Unit = { append ->
        pendingAppend = append
        multiPhotoPicker.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    val triggerSave: () -> Unit = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val hasPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (hasPermission) {
                viewModel.saveCopies()
            } else {
                legacyWritePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        } else {
            viewModel.saveCopies()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "MetaFoto",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Copias con nueva fecha de captura",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    if (uiState.selectedPhotos.isNotEmpty() && !uiState.isSaving) {
                        IconButton(onClick = { viewModel.clearSelection() }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Limpiar selección",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (uiState.selectedPhotos.isNotEmpty()) {
                SaveBottomBar(
                    photoCount = uiState.selectedPhotos.size,
                    isSaving = uiState.isSaving,
                    completed = uiState.saveProgressCompleted,
                    total = uiState.saveProgressTotal,
                    onSaveClick = triggerSave,
                )
            }
        },
    ) { innerPadding ->
        if (uiState.isLoadingPhotos) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Leyendo metadatos de las fotos…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (uiState.selectedPhotos.isEmpty()) {
            EmptySelectionContent(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                onPickSingle = { launchSinglePicker(false) },
                onPickMultiple = { launchMultiPicker(false) },
            )
        } else {
            PhotoEditorContent(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                uiState = uiState,
                onAddSingle = { launchSinglePicker(true) },
                onAddMultiple = { launchMultiPicker(true) },
                onRemovePhoto = viewModel::removePhoto,
                onOpenDatePicker = { showDatePicker = true },
                onOpenTimePicker = { showTimePicker = true },
                onQuickOffset = viewModel::applyQuickDateOffset,
                onCopyFirstOriginalDate = viewModel::setDateFromFirstOriginal,
                onBatchModeChange = viewModel::updateBatchMode,
                onSequentialStepChange = viewModel::updateSequentialStep,
                onRenameToggle = viewModel::updateRenameWithNewDate,
                onDestinationFolderChange = { folder ->
                    if (folder == DestinationFolder.CUSTOM) {
                        folderPicker.launch(uiState.customDestination?.treeUri)
                    } else {
                        viewModel.updateDestinationFolder(folder)
                    }
                },
                onPickCustomFolder = {
                    folderPicker.launch(uiState.customDestination?.treeUri)
                },
                onStorageTargetChange = viewModel::updateSelectedStorage,
                onRequestAllFilesAccess = openAllFilesPermissionSettings,
            )
        }
    }

    if (showDatePicker) {
        PhotoDatePickerDialog(
            initialDate = uiState.targetDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { newDate ->
                viewModel.updateTargetDate(newDate)
                showDatePicker = false
            },
        )
    }

    if (showTimePicker) {
        PhotoTimePickerDialog(
            initialTime = uiState.targetTime,
            onDismiss = { showTimePicker = false },
            onConfirm = { hour, minute ->
                viewModel.updateTargetTime(hour, minute)
                showTimePicker = false
            },
        )
    }

    uiState.saveResults?.let { results ->
        SaveResultsDialog(
            results = results,
            destinationSummary = uiState.destinationSummary,
            hasAllFilesAccess = uiState.hasAllFilesAccess,
            onOpenGallery = {
                val firstSaved = results.firstOrNull { it.isSuccess }?.savedUri
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    if (firstSaved != null) {
                        setDataAndType(firstSaved, "image/*")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    } else {
                        setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                    }
                }
                runCatching { context.startActivity(intent) }.onFailure {
                    viewModel.showMessage("No se encontró una app de galería para abrir la imagen.")
                }
            },
            onKeepEditing = { viewModel.dismissResults(clearAfterwards = false) },
            onNewSelection = { viewModel.dismissResults(clearAfterwards = true) },
        )
    }
}

@Composable
private fun EmptySelectionContent(
    modifier: Modifier = Modifier,
    onPickSingle: () -> Unit,
    onPickMultiple: () -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ),
                shape = RoundedCornerShape(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "Cambia la fecha de tus fotos",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Crea nuevas copias con la fecha y hora que elijas en MetaFoto (por defecto) o en la carpeta que tú escojas. Tus fotos originales permanecen intactas.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = onPickSingle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AddPhotoAlternate,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Elegir 1 foto",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FilledTonalButton(
                        onClick = onPickMultiple,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Elegir varias fotos (en lote)",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }

        item {
            OutlinedCard(
                shape = RoundedCornerShape(18.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "¿Qué actualiza cada copia?",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FeatureBullet(
                        icon = Icons.Outlined.CalendarMonth,
                        title = "Metadatos EXIF y fecha del archivo",
                        subtitle = "Fecha de captura original, zona horaria y marca de tiempo del archivo para Galería y Gestor de Archivos.",
                    )
                    FeatureBullet(
                        icon = Icons.Outlined.Folder,
                        title = "Tú eliges dónde guardar",
                        subtitle = "Por defecto guarda en Imágenes/MetaFoto, o puedes elegir Cámara (DCIM) o cualquier carpeta de tu celular o Tarjeta SD.",
                    )
                    FeatureBullet(
                        icon = Icons.Outlined.Tune,
                        title = "Flexible para lotes",
                        subtitle = "Asigna la misma fecha, horarios escalonados o conserva el tiempo real entre fotos.",
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureBullet(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoEditorContent(
    modifier: Modifier = Modifier,
    uiState: PhotoEditorUiState,
    onAddSingle: () -> Unit,
    onAddMultiple: () -> Unit,
    onRemovePhoto: (Uri) -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpenTimePicker: () -> Unit,
    onQuickOffset: (daysDelta: Long, monthsDelta: Long, yearsDelta: Long, resetToNow: Boolean) -> Unit,
    onCopyFirstOriginalDate: () -> Unit,
    onBatchModeChange: (BatchDateMode) -> Unit,
    onSequentialStepChange: (SequentialStep) -> Unit,
    onRenameToggle: (Boolean) -> Unit,
    onDestinationFolderChange: (DestinationFolder) -> Unit,
    onPickCustomFolder: () -> Unit,
    onStorageTargetChange: (String) -> Unit,
    onRequestAllFilesAccess: () -> Unit,
) {
    val computedDates = uiState.computedTargetDates
    val isBatch = uiState.selectedPhotos.size > 1

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Selected photos section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (isBatch) {
                            "${uiState.selectedPhotos.size} fotos seleccionadas"
                        } else {
                            "1 foto seleccionada"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onAddSingle,
                            enabled = !uiState.isSaving,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("+ 1", style = MaterialTheme.typography.labelLarge)
                        }
                        OutlinedButton(
                            onClick = onAddMultiple,
                            enabled = !uiState.isSaving,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("+ Varias", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                if (!isBatch) {
                    SinglePhotoPreviewCard(
                        photo = uiState.selectedPhotos.first(),
                        targetDate = computedDates.firstOrNull() ?: uiState.baseTargetDateTime,
                        onRemove = { onRemovePhoto(uiState.selectedPhotos.first().uri) },
                        enabled = !uiState.isSaving,
                    )
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        itemsIndexed(
                            items = uiState.selectedPhotos,
                            key = { _, item -> item.uri.toString() },
                        ) { index, photo ->
                            BatchPhotoCard(
                                index = index + 1,
                                photo = photo,
                                targetDate = computedDates.getOrElse(index) { uiState.baseTargetDateTime },
                                onRemove = { onRemovePhoto(photo.uri) },
                                enabled = !uiState.isSaving,
                            )
                        }
                    }
                }
            }
        }

        // 2. New date & time picker section
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = if (isBatch) "Nueva fecha y hora inicial" else "Nueva fecha y hora",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        DateOrTimeTile(
                            modifier = Modifier.weight(1.35f),
                            icon = Icons.Outlined.CalendarMonth,
                            label = "Fecha",
                            value = uiState.targetDate.format(displayFullDateFormatter)
                                .replaceFirstChar { it.titlecase(spanishLocale) },
                            enabled = !uiState.isSaving,
                            onClick = onOpenDatePicker,
                        )
                        DateOrTimeTile(
                            modifier = Modifier.weight(1f),
                            icon = Icons.Outlined.Schedule,
                            label = "Hora",
                            value = uiState.targetTime.format(displayTimeFormatter),
                            enabled = !uiState.isSaving,
                            onClick = onOpenTimePicker,
                        )
                    }

                    Text(
                        text = "Ajuste rápido",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        AssistChip(
                            onClick = { onQuickOffset(-1, 0, 0, false) },
                            enabled = !uiState.isSaving,
                            label = { Text("-1 día") },
                        )
                        AssistChip(
                            onClick = { onQuickOffset(-7, 0, 0, false) },
                            enabled = !uiState.isSaving,
                            label = { Text("-1 semana") },
                        )
                        AssistChip(
                            onClick = { onQuickOffset(0, -1, 0, false) },
                            enabled = !uiState.isSaving,
                            label = { Text("-1 mes") },
                        )
                        AssistChip(
                            onClick = { onQuickOffset(0, 0, -1, false) },
                            enabled = !uiState.isSaving,
                            label = { Text("-1 año") },
                        )
                        AssistChip(
                            onClick = { onQuickOffset(0, 0, 0, true) },
                            enabled = !uiState.isSaving,
                            label = { Text("Hoy") },
                        )
                        if (uiState.selectedPhotos.firstOrNull()?.originalDateTaken != null) {
                            AssistChip(
                                onClick = onCopyFirstOriginalDate,
                                enabled = !uiState.isSaving,
                                label = { Text("Usar fecha original") },
                            )
                        }
                    }
                }
            }
        }

        // 3. Batch mode options (only when multiple photos are selected)
        item {
            AnimatedVisibility(visible = isBatch) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Cómo aplicar la fecha al lote",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BatchDateMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = uiState.batchMode == mode,
                                    onClick = { onBatchModeChange(mode) },
                                    enabled = !uiState.isSaving,
                                    label = { Text(mode.title) },
                                )
                            }
                        }

                        Text(
                            text = uiState.batchMode.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (uiState.batchMode == BatchDateMode.SEQUENTIAL) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                            Text(
                                text = "Intervalo entre cada foto",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SequentialStep.entries.forEach { step ->
                                    FilterChip(
                                        selected = uiState.sequentialStep == step,
                                        onClick = { onSequentialStepChange(step) },
                                        enabled = !uiState.isSaving,
                                        label = { Text(step.label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Copy & destination options
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Destino y opciones de la copia",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    // Destination folder selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Carpeta de destino",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DestinationFolder.entries.forEach { folder ->
                                val isSelected = uiState.destinationFolder == folder
                                val chipLabel = if (folder == DestinationFolder.CUSTOM && uiState.customDestination != null) {
                                    "Otra carpeta"
                                } else {
                                    folder.label
                                }
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { onDestinationFolderChange(folder) },
                                    enabled = !uiState.isSaving,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = when (folder) {
                                                DestinationFolder.CAMERA -> Icons.Outlined.CameraAlt
                                                DestinationFolder.CUSTOM -> Icons.Outlined.CreateNewFolder
                                                DestinationFolder.METAFOTO -> Icons.Outlined.Folder
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(chipLabel) },
                                )
                            }
                        }

                        if (uiState.destinationFolder == DestinationFolder.CUSTOM && uiState.customDestination != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = uiState.customDestination.displayPath,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = onPickCustomFolder,
                                    enabled = !uiState.isSaving,
                                ) {
                                    Text("Cambiar")
                                }
                            }
                        }
                    }

                    // Storage selector (shown for preset folders when an SD card / secondary volume is available)
                    if (uiState.destinationFolder != DestinationFolder.CUSTOM && uiState.availableStorageTargets.size > 1) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Almacenamiento",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                uiState.availableStorageTargets.forEach { target ->
                                    FilterChip(
                                        selected = uiState.selectedStorageTarget?.volumeName == target.volumeName,
                                        onClick = { onStorageTargetChange(target.volumeName) },
                                        enabled = !uiState.isSaving,
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Outlined.SdStorage,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        },
                                        label = { Text(target.label) },
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Se guardará una copia nueva en ${uiState.destinationSummary}. Tu foto original no se altera.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        ) {
                            Text(
                                text = "Renombrar con la nueva fecha",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Ejemplo: ${uiState.exampleOutputFileName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Switch(
                            checked = uiState.renameWithNewDate,
                            onCheckedChange = onRenameToggle,
                            enabled = !uiState.isSaving,
                        )
                    }

                    // Android 11+ optional permission for exact File Manager timestamps
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        HorizontalDivider()

                        if (uiState.hasAllFilesAccess) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VerifiedUser,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Fecha en Gestor de Archivos activa: se sincroniza también la fecha del archivo.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "¿Ver también la fecha en el Gestor de Archivos?",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                        Text(
                                            text = "Activa \"Acceso a todos los archivos\" para cambiar la fecha real del archivo (evita que muestre la hora actual).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                    TextButton(
                                        onClick = onRequestAllFilesAccess,
                                        enabled = !uiState.isSaving,
                                    ) {
                                        Text("Activar")
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.selectedPhotos.any { it.willConvertToJpeg }) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Alguna foto está en formato HEIC/HEIF y su copia se guardará en JPG de alta calidad para escribir la fecha EXIF.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SinglePhotoPreviewCard(
    photo: SelectedPhoto,
    targetDate: ZonedDateTime,
    onRemove: () -> Unit,
    enabled: Boolean,
) {
    val context = LocalContext.current

    OutlinedCard(
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = photo.uri,
                contentDescription = photo.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = photo.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val originalText = photo.originalDateTaken
                    ?.format(displayDateTimeFullFormatter)
                    ?: "Sin fecha EXIF registrada"
                Text(
                    text = "Original: $originalText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text(
                    text = "Nueva: ${targetDate.format(displayDateTimeFullFormatter)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )

                val details = buildList {
                    if (photo.sizeBytes > 0L) {
                        add(Formatter.formatShortFileSize(context, photo.sizeBytes))
                    }
                    photo.cameraModel?.let { add(it) }
                }.joinToString(" · ")

                if (details.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = details,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            IconButton(
                onClick = onRemove,
                enabled = enabled,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Quitar foto",
                )
            }
        }
    }
}

@Composable
private fun BatchPhotoCard(
    index: Int,
    photo: SelectedPhoto,
    targetDate: ZonedDateTime,
    onRemove: () -> Unit,
    enabled: Boolean,
) {
    OutlinedCard(
        modifier = Modifier.width(148.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.15f),
            ) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = photo.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = "#$index",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(26.dp)
                        .clickable(enabled = enabled, onClick = onRemove),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Quitar foto #$index",
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = photo.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = targetDate.format(displayDateTimeShortFormatter),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun DateOrTimeTile(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = modifier.clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SaveBottomBar(
    photoCount: Int,
    isSaving: Boolean,
    completed: Int,
    total: Int,
    onSaveClick: () -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (isSaving && total > 0) {
                LinearProgressIndicator(
                    progress = { (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }

            Button(
                onClick = onSaveClick,
                enabled = !isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Guardando $completed de $total…",
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.SaveAlt,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (photoCount == 1) {
                            "Guardar nueva copia en galería"
                        } else {
                            "Guardar $photoCount copias en galería"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val initialUtcMillis = remember(initialDate) {
        initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialUtcMillis,
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = datePickerState.selectedDateMillis
                    if (millis != null) {
                        val picked = Instant.ofEpochMilli(millis)
                            .atZone(ZoneOffset.UTC)
                            .toLocalDate()
                        onConfirm(picked)
                    } else {
                        onDismiss()
                    }
                },
            ) {
                Text("Aceptar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoTimePickerDialog(
    initialTime: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = true,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Elegir hora",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(timePickerState.hour, timePickerState.minute) },
            ) {
                Text("Aceptar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}

@Composable
private fun SaveResultsDialog(
    results: List<SavePhotoResult>,
    destinationSummary: String,
    hasAllFilesAccess: Boolean,
    onOpenGallery: () -> Unit,
    onKeepEditing: () -> Unit,
    onNewSelection: () -> Unit,
) {
    val succeeded = results.count { it.isSuccess }
    val failed = results.size - succeeded
    val allFileDatesSynced = results.filter { it.isSuccess }.all { it.fileTimestampSynced }

    AlertDialog(
        onDismissRequest = onKeepEditing,
        icon = {
            Icon(
                imageVector = if (failed == 0) {
                    Icons.Outlined.CheckCircle
                } else {
                    Icons.Outlined.ErrorOutline
                },
                contentDescription = null,
                tint = if (failed == 0) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.size(32.dp),
            )
        },
        title = {
            Text(
                text = when {
                    failed == 0 && succeeded == 1 -> "¡Copia guardada!"
                    failed == 0 -> "¡$succeeded copias guardadas!"
                    succeeded > 0 -> "Guardado parcial ($succeeded/${results.size})"
                    else -> "No se pudo guardar"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (succeeded > 0) {
                    val syncSummary = if (allFileDatesSynced) {
                        "Se actualizaron EXIF, galería y la fecha del archivo en $destinationSummary."
                    } else if (!hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        "EXIF y galería actualizados en $destinationSummary. Para que el Gestor de Archivos también muestre la fecha antigua, activa \"Acceso a todos los archivos\"."
                    } else {
                        "EXIF y galería actualizados en $destinationSummary. El sistema o la tarjeta SD no permitió modificar la fecha del sistema de archivos."
                    }
                    Text(
                        text = syncSummary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                results.take(5).forEach { item ->
                    val label = if (item.isSuccess) {
                        "${item.savedFileName} · ${item.appliedDateTime.format(displayDateTimeShortFormatter)}"
                    } else {
                        "${item.sourceName}: ${item.errorMessage}"
                    }
                    Text(
                        text = "• $label",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.isSuccess) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }

                if (results.size > 5) {
                    Text(
                        text = "… y ${results.size - 5} más.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (succeeded > 0) {
                Button(onClick = onOpenGallery) {
                    Text("Abrir galería")
                }
            } else {
                TextButton(onClick = onKeepEditing) {
                    Text("Cerrar")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onNewSelection) {
                Text("Elegir otras")
            }
        },
    )
}
