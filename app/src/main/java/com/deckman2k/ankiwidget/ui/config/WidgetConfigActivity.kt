package com.deckman2k.ankiwidget.ui.config

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import com.deckman2k.ankiwidget.data.AnkiDroidRepository
import com.deckman2k.ankiwidget.data.model.AnkiConnectionStatus
import com.deckman2k.ankiwidget.data.model.DeckInfo
import com.deckman2k.ankiwidget.data.model.GradingMode
import com.deckman2k.ankiwidget.widget.AnkiReviewWidgetReceiver
import com.deckman2k.ankiwidget.widget.WidgetSyncManager
import com.deckman2k.ankiwidget.widget.formatDeckSelectionSummary
import com.deckman2k.ankiwidget.widget.toWidgetSnapshot
import com.deckman2k.ankiwidget.worker.WidgetRefreshWorker
import kotlinx.coroutines.launch

class WidgetConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(
                RESULT_CANCELED,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            )
        }

        val repository = AnkiDroidRepository(this)

        setContent {
            MaterialTheme {
                WidgetConfigScreen(
                    appWidgetId = appWidgetId,
                    repository = repository,
                    onSaveWidget = {
                        val resultIntent = Intent().putExtra(
                            AppWidgetManager.EXTRA_APPWIDGET_ID,
                            appWidgetId
                        )
                        setResult(RESULT_OK, resultIntent)
                        WidgetRefreshWorker.schedulePeriodic(this)
                        finish()
                    },
                    onPinWidget = {
                        val mgr = AppWidgetManager.getInstance(this)
                        if (mgr.isRequestPinAppWidgetSupported) {
                            val provider = ComponentName(this, AnkiReviewWidgetReceiver::class.java)
                            mgr.requestPinAppWidget(provider, null, null)
                        } else {
                            Toast.makeText(
                                this,
                                "Add the 'Anki Review' widget from your launcher's widget picker.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    onOpenAnkiDroid = {
                        val pkg = repository.getInstalledAnkiPackageName()
                        val launchIntent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
                        if (launchIntent != null) {
                            startActivity(launchIntent)
                        } else {
                            Toast.makeText(this, "AnkiDroid is not installed.", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetConfigScreen(
    appWidgetId: Int,
    repository: AnkiDroidRepository,
    onSaveWidget: () -> Unit,
    onPinWidget: () -> Unit,
    onOpenAnkiDroid: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val isWidgetConfigureMode = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID

    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<AnkiConnectionStatus>(AnkiConnectionStatus.Ready) }
    var decks by remember { mutableStateOf<List<DeckInfo>>(emptyList()) }

    var initializedFromWidget by remember { mutableStateOf(false) }
    var selectedDeckIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var gradingMode by remember { mutableStateOf(GradingMode.PASS_FAIL) }
    var furiganaEnabled by remember { mutableStateOf(true) }

    suspend fun reloadData() {
        loading = true
        if (isWidgetConfigureMode && !initializedFromWidget) {
            runCatching {
                val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
                val prefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
                val snap = prefs.toWidgetSnapshot()
                selectedDeckIds = snap.deckIds.toSet()
                gradingMode = snap.gradingMode
                furiganaEnabled = snap.furiganaEnabled
            }
            initializedFromWidget = true
        }
        val currentStatus = repository.checkStatus()
        status = currentStatus
        decks = if (currentStatus is AnkiConnectionStatus.Ready) {
            repository.getDecks()
        } else {
            emptyList()
        }
        loading = false
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        scope.launch { reloadData() }
    }

    LaunchedEffect(appWidgetId) {
        reloadData()
    }

    val deckSelectionSummary = formatDeckSelectionSummary(selectedDeckIds, decks)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (isWidgetConfigureMode) "Configure Anki Widget" else "AnkiDroid Review Widget"
                    )
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatusCard(
                status = status,
                onRequestPermission = {
                    permissionLauncher.launch(AnkiDroidRepository.ANKIDROID_PERMISSION)
                },
                onOpenAnkiDroid = onOpenAnkiDroid,
                onRecheck = { scope.launch { reloadData() } }
            )

            // Grading mode toggle (Pass/Fail default vs 4-button)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Grading Buttons",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = gradingMode == GradingMode.PASS_FAIL,
                            onClick = { gradingMode = GradingMode.PASS_FAIL },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) {
                            Text("Pass / Fail")
                        }
                        SegmentedButton(
                            selected = gradingMode == GradingMode.FOUR_BUTTON,
                            onClick = { gradingMode = GradingMode.FOUR_BUTTON },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text("4-Button")
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (gradingMode == GradingMode.PASS_FAIL) {
                            "Fail (Again) on the left, Pass (Good) on the right."
                        } else {
                            "Again, Hard, Good, Easy from left to right."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Furigana toggle
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { furiganaEnabled = !furiganaEnabled }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Render Furigana Above Kanji (Back)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Draws <ruby> and kanji[kana] readings on the answer side.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = furiganaEnabled,
                        onCheckedChange = { furiganaEnabled = it }
                    )
                }
            }

            Column {
                Text(
                    text = "Deck Selection",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (selectedDeckIds.isEmpty()) {
                        "Active: All Decks"
                    } else {
                        "Active (${selectedDeckIds.size}): $deckSelectionSummary"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedDeckIds = emptySet() }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedDeckIds.isEmpty(),
                                onClick = { selectedDeckIds = emptySet() }
                            )
                            Column(modifier = Modifier.padding(start = 8.dp)) {
                                Text(
                                    text = "All Decks",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selectedDeckIds.isEmpty()) {
                                        FontWeight.SemiBold
                                    } else {
                                        FontWeight.Normal
                                    }
                                )
                                Text(
                                    text = "Use AnkiDroid's default study queue",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                    items(decks, key = { it.id }) { deck ->
                        val checked = deck.id in selectedDeckIds
                        val toggleDeck = {
                            selectedDeckIds = if (checked) {
                                selectedDeckIds - deck.id
                            } else {
                                selectedDeckIds + deck.id
                            }
                        }
                        DeckCheckRow(
                            name = deck.name,
                            subtitle = "New ${deck.newCount} • Learn ${deck.learnCount} • Due ${deck.reviewCount}",
                            checked = checked,
                            onToggle = toggleDeck
                        )
                        HorizontalDivider()
                    }
                }
            }

            if (isWidgetConfigureMode) {
                Button(
                    onClick = {
                        saving = true
                        scope.launch {
                            val orderedIds = decks
                                .map { it.id }
                                .filter { it in selectedDeckIds }
                                .ifEmpty { selectedDeckIds.toList() }
                            WidgetSyncManager.saveConfigAndRefresh(
                                context = context,
                                appWidgetId = appWidgetId,
                                deckIds = orderedIds,
                                deckName = deckSelectionSummary,
                                gradingMode = gradingMode,
                                furiganaEnabled = furiganaEnabled
                            )
                            onSaveWidget()
                        }
                    },
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (saving) "Saving..." else "Save & Load Reviews")
                }
            } else {
                Button(
                    onClick = onPinWidget,
                    enabled = status is AnkiConnectionStatus.Ready,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Add Widget to Home Screen")
                }
            }
        }
    }
}

@Composable
private fun StatusCard(
    status: AnkiConnectionStatus,
    onRequestPermission: () -> Unit,
    onOpenAnkiDroid: () -> Unit,
    onRecheck: () -> Unit
) {
    val isReady = status is AnkiConnectionStatus.Ready
    val containerColor = if (isReady) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = when (status) {
                    AnkiConnectionStatus.Ready -> "AnkiDroid API Connected"
                    AnkiConnectionStatus.AnkiDroidNotInstalled -> "AnkiDroid Not Installed"
                    AnkiConnectionStatus.PermissionDenied -> "Database Permission Needed"
                    is AnkiConnectionStatus.ApiDisabledOrUnavailable -> "Enable AnkiDroid API"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = when (status) {
                    AnkiConnectionStatus.Ready ->
                        "Ready to pull due cards and submit reviews without opening AnkiDroid."
                    AnkiConnectionStatus.AnkiDroidNotInstalled ->
                        "Install AnkiDroid first so the widget can read your decks."
                    AnkiConnectionStatus.PermissionDenied ->
                        "Grant AnkiDroid database access so the widget can read and grade cards."
                    is AnkiConnectionStatus.ApiDisabledOrUnavailable ->
                        status.message
                },
                style = MaterialTheme.typography.bodySmall
            )
            if (!isReady) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (status) {
                        AnkiConnectionStatus.PermissionDenied -> {
                            Button(onClick = onRequestPermission) {
                                Text("Grant Permission")
                            }
                        }
                        is AnkiConnectionStatus.ApiDisabledOrUnavailable -> {
                            Button(onClick = onOpenAnkiDroid) {
                                Text("Open AnkiDroid")
                            }
                        }
                        AnkiConnectionStatus.AnkiDroidNotInstalled,
                        AnkiConnectionStatus.Ready -> Unit
                    }
                    OutlinedButton(onClick = onRecheck) {
                        Text("Recheck")
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckCheckRow(
    name: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
