// SPDX-License-Identifier: GPL-3.0-or-later
package app.spectra.tweaker.captions

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlignHorizontalCenter
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FormatLineSpacing
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalAlignCenter
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.WidthNormal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.spectra.tweaker.captions.m3e.SpectraExpressiveTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SpectraExpressiveTheme {
                CaptionAddonScreen()
            }
        }
    }
}

private enum class CaptionTab(val label: String, val icon: ImageVector) {
    SETUP("Setup", Icons.Rounded.Download),
    POSITION("Position", Icons.Rounded.OpenWith),
    STYLE("Style", Icons.Rounded.Tune),
}

private val QuickLanguages = listOf(
    "en" to "English",
    "hi" to "हिन्दी",
    "mr" to "मराठी",
    "ur" to "اردو",
    "es" to "Español",
    "fr" to "Français",
    "de" to "Deutsch",
    "ja" to "日本語",
)

private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val outer = 22.dp
    val inner = 6.dp
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionAddonScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val running by LiveCaptionService.isRunning.collectAsState()
    val prefs = remember { CaptionPrefs.prefs(context) }
    val scheme = MaterialTheme.colorScheme

    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    var tab by rememberSaveable { mutableStateOf(CaptionTab.SETUP) }
    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAudio by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    var hasNotifications by remember { mutableStateOf(!needsNotif || granted(Manifest.permission.POST_NOTIFICATIONS)) }
    var selectedLang by remember { mutableStateOf(CaptionModelStore.selectedLang(context)) }
    var modelReady by remember { mutableStateOf(CaptionModelStore.isReady(context, selectedLang)) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    var anchor by remember { mutableStateOf(CaptionPrefs.anchor(prefs)) }
    var offsetY by remember { mutableIntStateOf(CaptionPrefs.offsetY(prefs)) }
    var textSp by remember { mutableFloatStateOf(CaptionPrefs.textSp(prefs)) }
    var widthPct by remember { mutableIntStateOf(CaptionPrefs.widthPct(prefs)) }
    var opacity by remember { mutableFloatStateOf(CaptionPrefs.opacity(prefs)) }
    var maxLines by remember { mutableIntStateOf(CaptionPrefs.maxLines(prefs)) }
    var locked by remember { mutableStateOf(CaptionPrefs.locked(prefs)) }
    var showClose by remember { mutableStateOf(CaptionPrefs.showClose(prefs)) }
    var snap by remember { mutableStateOf(CaptionPrefs.snap(prefs)) }

    fun reloadPrefs() {
        anchor = CaptionPrefs.anchor(prefs)
        offsetY = CaptionPrefs.offsetY(prefs)
        textSp = CaptionPrefs.textSp(prefs)
        widthPct = CaptionPrefs.widthPct(prefs)
        opacity = CaptionPrefs.opacity(prefs)
        maxLines = CaptionPrefs.maxLines(prefs)
        locked = CaptionPrefs.locked(prefs)
        showClose = CaptionPrefs.showClose(prefs)
        snap = CaptionPrefs.snap(prefs)
    }

    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasAudio = it }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasNotifications = it }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlay = Settings.canDrawOverlays(context)
                hasAudio = granted(Manifest.permission.RECORD_AUDIO)
                hasNotifications = !needsNotif || granted(Manifest.permission.POST_NOTIFICATIONS)
                selectedLang = CaptionModelStore.selectedLang(context)
                modelReady = CaptionModelStore.isReady(context, selectedLang)
                reloadPrefs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val coreReadyCount = listOf(hasOverlay, hasAudio, modelReady).count { it }
    val allReady = coreReadyCount == 3

    Scaffold(
        containerColor = scheme.surface,
        contentColor = scheme.onSurface,
        topBar = {
            Surface(
                color = scheme.surfaceContainer,
                shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ClosedCaption,
                            contentDescription = null,
                            tint = scheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Spectra Captions",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Offline live captions",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    StatusChip(
                        label = when {
                            running -> "Active"
                            allReady -> "Ready"
                            else -> "$coreReadyCount/3"
                        },
                        containerColor = when {
                            running -> scheme.primary
                            allReady -> scheme.secondaryContainer
                            else -> scheme.surfaceContainerHighest
                        },
                        contentColor = when {
                            running -> scheme.onPrimary
                            allReady -> scheme.onSecondaryContainer
                            else -> scheme.onSurfaceVariant
                        },
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Hero card with subtle breathing ambient glow when active
            item(key = "hero") {
                val heroBg by animateColorAsState(
                    targetValue = if (running) scheme.primaryContainer else scheme.surfaceContainerHigh,
                    animationSpec = tween(320),
                    label = "hero_bg",
                )
                val heroFg by animateColorAsState(
                    targetValue = if (running) scheme.onPrimaryContainer else scheme.onSurface,
                    animationSpec = tween(320),
                    label = "hero_fg",
                )
                val glowTransition = rememberInfiniteTransition(label = "hero_glow")
                val glowAlpha by glowTransition.animateFloat(
                    initialValue = 0.08f,
                    targetValue = 0.22f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(2200, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "hero_glow_alpha",
                )
                val glowColor = scheme.primary
                Surface(
                    color = heroBg,
                    contentColor = heroFg,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (running) {
                                Modifier.drawBehind {
                                    drawRoundRect(
                                        brush = Brush.radialGradient(
                                            colors = listOf(glowColor.copy(alpha = glowAlpha), Color.Transparent),
                                            center = androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.1f),
                                            radius = size.width * 0.85f,
                                        ),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()),
                                    )
                                }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = when {
                                    running -> "Captioning live audio"
                                    allReady -> "Ready to start"
                                    else -> "Finish setup to start"
                                },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = when {
                                    running -> "On-device recognition for media and games."
                                    allReady -> "Tap Start whenever media plays on your device."
                                    else -> "$coreReadyCount of 3 required steps complete."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = heroFg.copy(alpha = 0.78f),
                            )
                        }

                        if (allReady) {
                            Button(
                                onClick = { LiveCaptionService.toggle(context) },
                                shape = CircleShape,
                                colors = if (running) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = scheme.error,
                                        contentColor = scheme.onError,
                                    )
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = scheme.primary,
                                        contentColor = scheme.onPrimary,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) {
                                Icon(
                                    imageVector = if (running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(if (running) "Stop captions" else "Start captions")
                            }
                        } else {
                            val nextLabel = when {
                                !hasOverlay -> "Allow overlay"
                                !hasAudio -> "Allow microphone"
                                else -> "Download speech model"
                            }
                            FilledTonalButton(
                                onClick = {
                                    when {
                                        !hasOverlay -> context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                        !hasAudio -> audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        else -> tab = CaptionTab.SETUP
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text(nextLabel)
                            }
                        }
                    }
                }
            }

            // Connected 3-tab segmented switcher
            item(key = "tabs") {
                ConnectedSegmentedBar(
                    options = CaptionTab.entries.map { it.name to it.label },
                    icons = CaptionTab.entries.map { it.icon },
                    selectedId = tab.name,
                    onSelected = { tab = CaptionTab.valueOf(it) },
                )
            }

            // Tab content
            item(key = "tab_content") {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                        (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { dir * it / 8 })
                            .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(180)) { -dir * it / 12 })
                    },
                    label = "caption_tab",
                ) { activeTab ->
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        when (activeTab) {
                            CaptionTab.SETUP -> {
                                // Permissions
                                val permCount = if (needsNotif) 3 else 2
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    SectionHeading("Permissions")
                                    Spacer(Modifier.height(6.dp))
                                    ActionGroupRow(
                                        icon = Icons.Rounded.Layers,
                                        title = "Display over apps",
                                        subtitle = if (hasOverlay) "Granted" else "Show floating caption box",
                                        done = hasOverlay,
                                        actionLabel = if (hasOverlay) null else "Grant",
                                        shape = groupShape(0, permCount),
                                        onClick = {
                                            if (!hasOverlay) {
                                                context.startActivity(
                                                    Intent(
                                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                        Uri.parse("package:${context.packageName}"),
                                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        },
                                    )
                                    ActionGroupRow(
                                        icon = Icons.Rounded.Mic,
                                        title = "Microphone access",
                                        subtitle = if (hasAudio) "Granted" else "Required for audio capture",
                                        done = hasAudio,
                                        actionLabel = if (hasAudio) null else "Grant",
                                        shape = groupShape(1, permCount),
                                        onClick = {
                                            if (!hasAudio) audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        },
                                    )
                                    if (needsNotif) {
                                        ActionGroupRow(
                                            icon = Icons.Rounded.Notifications,
                                            title = "Notifications",
                                            subtitle = if (hasNotifications) "Granted" else "Stop button while active",
                                            done = hasNotifications,
                                            actionLabel = if (hasNotifications) null else "Grant",
                                            shape = groupShape(2, permCount),
                                            onClick = {
                                                if (!hasNotifications) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            },
                                        )
                                    }
                                }

                                // Speech Model (tinyasr)
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    SectionHeading("Offline speech model")
                                    Spacer(Modifier.height(6.dp))
                                    GroupCard(shape = groupShape(0, 2)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            IconBadge(Icons.Rounded.Translate)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Language",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    maxLines = 1,
                                                )
                                                Text(
                                                    text = "tinyasr • ~35 MB per bundle",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            QuickLanguages.forEach { (code, name) ->
                                                FilterChip(
                                                    selected = selectedLang == code,
                                                    onClick = {
                                                        selectedLang = code
                                                        CaptionModelStore.setSelectedLang(context, code)
                                                        modelReady = CaptionModelStore.isReady(context, code)
                                                    },
                                                    label = { Text(name, maxLines = 1) },
                                                )
                                            }
                                        }
                                    }

                                    val current = progress
                                    GroupCard(shape = groupShape(1, 2)) {
                                        if (current != null) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "Downloading model…",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                )
                                                Text(
                                                    text = "${(current * 100).toInt()}%",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = scheme.primary,
                                                )
                                            }
                                            Spacer(Modifier.height(10.dp))
                                            LinearProgressIndicator(
                                                progress = { current },
                                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                                            )
                                        } else {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                IconBadge(
                                                    icon = if (modelReady) Icons.Rounded.Check else Icons.Rounded.Download,
                                                    containerColor = if (modelReady) scheme.primaryContainer else scheme.secondaryContainer,
                                                    contentColor = if (modelReady) scheme.onPrimaryContainer else scheme.onSecondaryContainer,
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (modelReady) "Model installed" else "Download required",
                                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        maxLines = 1,
                                                    )
                                                    Text(
                                                        text = if (modelReady) "Works fully offline." else "From HuggingFace",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = scheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                    )
                                                }
                                                if (modelReady) {
                                                    TextButton(
                                                        enabled = !running,
                                                        onClick = {
                                                            CaptionModelStore.delete(context)
                                                            modelReady = false
                                                        },
                                                    ) {
                                                        Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(18.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Delete", color = if (!running) scheme.error else scheme.onSurfaceVariant)
                                                    }
                                                } else {
                                                    Button(
                                                        onClick = {
                                                            error = null
                                                            progress = 0f
                                                            scope.launch {
                                                                try {
                                                                    CaptionModelStore.download(context.applicationContext, selectedLang) {
                                                                        progress = it
                                                                    }
                                                                    modelReady = true
                                                                } catch (e: CancellationException) {
                                                                    throw e
                                                                } catch (e: Exception) {
                                                                    error = e.message ?: "Download failed"
                                                                } finally {
                                                                    progress = null
                                                                }
                                                            }
                                                        },
                                                        shape = CircleShape,
                                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                                    ) {
                                                        Text("Download")
                                                    }
                                                }
                                            }
                                            error?.let { msg ->
                                                Spacer(Modifier.height(10.dp))
                                                Text(
                                                    text = msg,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = scheme.error,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            CaptionTab.POSITION -> {
                                CaptionPreviewCard(textSp, widthPct, opacity, maxLines, showClose)

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    SectionHeading("Position")
                                    Spacer(Modifier.height(6.dp))
                                    GroupCard(shape = groupShape(0, 5)) {
                                        Text(
                                            text = "Anchor on screen",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        Text(
                                            text = if (anchor == CaptionAnchor.CUSTOM) {
                                                "Custom spot set by dragging. Pick a preset to reset."
                                            } else {
                                                "Or drag the box directly while captioning."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = scheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(12.dp))
                                        ConnectedSegmentedBar(
                                            options = listOf(
                                                CaptionAnchor.TOP.name to "Top",
                                                CaptionAnchor.CENTER.name to "Middle",
                                                CaptionAnchor.BOTTOM.name to "Bottom",
                                            ),
                                            icons = listOf(
                                                Icons.Rounded.VerticalAlignTop,
                                                Icons.Rounded.VerticalAlignCenter,
                                                Icons.Rounded.VerticalAlignBottom,
                                            ),
                                            selectedId = anchor.name,
                                            onSelected = { id ->
                                                val a = CaptionAnchor.valueOf(id)
                                                CaptionPrefs.applyPreset(prefs, a)
                                                anchor = a
                                                offsetY = CaptionPrefs.offsetY(prefs)
                                            },
                                        )
                                    }
                                    SliderGroupRow(
                                        icon = Icons.Rounded.Height,
                                        title = if (anchor == CaptionAnchor.CENTER) "Vertical offset" else "Edge distance",
                                        valueLabel = "$offsetY dp",
                                        value = offsetY.toFloat(),
                                        valueRange = if (anchor == CaptionAnchor.CENTER) -300f..300f else 0f..400f,
                                        onValueChange = { offsetY = it.roundToInt() },
                                        onValueChangeFinished = { prefs.edit().putInt(CaptionPrefs.KEY_OFFSET_Y, offsetY).apply() },
                                        shape = groupShape(1, 5),
                                    )
                                    ToggleGroupRow(
                                        icon = Icons.Rounded.Lock,
                                        title = "Lock position",
                                        subtitle = "Ignore touch drags on overlay",
                                        checked = locked,
                                        onCheckedChange = { locked = it; prefs.edit().putBoolean(CaptionPrefs.KEY_LOCKED, it).apply() },
                                        shape = groupShape(2, 5),
                                    )
                                    ToggleGroupRow(
                                        icon = Icons.Rounded.AlignHorizontalCenter,
                                        title = "Snap to center",
                                        subtitle = "Pull to middle when nearby",
                                        checked = snap,
                                        onCheckedChange = { snap = it; prefs.edit().putBoolean(CaptionPrefs.KEY_SNAP, it).apply() },
                                        shape = groupShape(3, 5),
                                    )
                                    ActionGroupRow(
                                        icon = Icons.Rounded.OpenWith,
                                        title = "Reset position",
                                        subtitle = "Back to bottom default",
                                        done = false,
                                        actionLabel = "Reset",
                                        shape = groupShape(4, 5),
                                        onClick = {
                                            CaptionPrefs.applyPreset(prefs, CaptionAnchor.BOTTOM)
                                            anchor = CaptionAnchor.BOTTOM
                                            offsetY = CaptionPrefs.offsetY(prefs)
                                        },
                                    )
                                }
                            }

                            CaptionTab.STYLE -> {
                                CaptionPreviewCard(textSp, widthPct, opacity, maxLines, showClose)

                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    SectionHeading("Appearance")
                                    Spacer(Modifier.height(6.dp))
                                    SliderGroupRow(
                                        icon = Icons.Rounded.TextFields,
                                        title = "Text size",
                                        valueLabel = "${textSp.roundToInt()} sp",
                                        value = textSp,
                                        valueRange = 12f..32f,
                                        steps = 19,
                                        onValueChange = { textSp = it },
                                        onValueChangeFinished = { prefs.edit().putFloat(CaptionPrefs.KEY_TEXT_SP, textSp).apply() },
                                        shape = groupShape(0, 6),
                                    )
                                    SliderGroupRow(
                                        icon = Icons.Rounded.WidthNormal,
                                        title = "Box width",
                                        valueLabel = "$widthPct%",
                                        value = widthPct.toFloat(),
                                        valueRange = 40f..100f,
                                        onValueChange = { widthPct = it.roundToInt() },
                                        onValueChangeFinished = { prefs.edit().putInt(CaptionPrefs.KEY_WIDTH, widthPct).apply() },
                                        shape = groupShape(1, 6),
                                    )
                                    SliderGroupRow(
                                        icon = Icons.Rounded.Opacity,
                                        title = "Background opacity",
                                        valueLabel = "${(opacity * 100).roundToInt()}%",
                                        value = opacity,
                                        valueRange = 0.2f..1f,
                                        onValueChange = { opacity = it },
                                        onValueChangeFinished = { prefs.edit().putFloat(CaptionPrefs.KEY_OPACITY, opacity).apply() },
                                        shape = groupShape(2, 6),
                                    )
                                    SliderGroupRow(
                                        icon = Icons.Rounded.FormatLineSpacing,
                                        title = "Max lines",
                                        valueLabel = "$maxLines",
                                        value = maxLines.toFloat(),
                                        valueRange = 1f..6f,
                                        steps = 4,
                                        onValueChange = { maxLines = it.roundToInt() },
                                        onValueChangeFinished = { prefs.edit().putInt(CaptionPrefs.KEY_MAX_LINES, maxLines).apply() },
                                        shape = groupShape(3, 6),
                                    )
                                    ToggleGroupRow(
                                        icon = Icons.Rounded.Close,
                                        title = "Close button",
                                        subtitle = "Show ✕ inside caption box",
                                        checked = showClose,
                                        onCheckedChange = { showClose = it; prefs.edit().putBoolean(CaptionPrefs.KEY_SHOW_CLOSE, it).apply() },
                                        shape = groupShape(4, 6),
                                    )
                                    ActionGroupRow(
                                        icon = Icons.Rounded.RestartAlt,
                                        title = "Reset defaults",
                                        subtitle = "Restore all caption settings",
                                        done = false,
                                        actionLabel = "Reset",
                                        danger = true,
                                        shape = groupShape(5, 6),
                                        onClick = {
                                            CaptionPrefs.resetLayout(prefs)
                                            reloadPrefs()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptionPreviewCard(
    textSp: Float,
    widthPct: Int,
    opacity: Float,
    maxLines: Int,
    showClose: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    GroupCard(shape = RoundedCornerShape(24.dp)) {
        Text(
            text = "Preview",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(widthPct / 100f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(27, 29, 34).copy(alpha = opacity))
                    .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 14.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = androidx.compose.ui.text.buildAnnotatedString {
                            append("Audio stays on your device while")
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(242, 243, 245).copy(alpha = 0.58f)))
                            append(" captions update live…")
                            pop()
                        },
                        color = Color(242, 243, 245),
                        fontSize = textSp.sp,
                        lineHeight = (textSp * 1.25f).sp,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (showClose) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedSegmentedBar(
    options: List<Pair<String, String>>,
    icons: List<ImageVector>,
    selectedId: String,
    onSelected: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val count = options.size
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, (id, label) ->
            val selected = id == selectedId
            val interactionSource = remember { MutableInteractionSource() }
            val pressed by interactionSource.collectIsPressedAsState()
            val corner by animateDpAsState(
                targetValue = if (selected || pressed) 24.dp else 6.dp,
                label = "seg_corner",
            )
            val shape = when {
                count == 1 -> RoundedCornerShape(24.dp)
                index == 0 -> RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp, topEnd = corner, bottomEnd = corner)
                index == count - 1 -> RoundedCornerShape(topStart = corner, bottomStart = corner, topEnd = 24.dp, bottomEnd = 24.dp)
                else -> RoundedCornerShape(corner)
            }
            val bg = if (selected) scheme.secondaryContainer else scheme.surfaceContainerHigh
            val fg = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .clip(shape)
                    .background(bg)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelected(id) },
                    )
                    .padding(horizontal = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = icons[index],
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

@Composable
private fun GroupCard(
    shape: RoundedCornerShape,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = shape,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            content = content,
        )
    }
}

@Composable
private fun IconBadge(
    icon: ImageVector,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun StatusChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun ActionGroupRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    done: Boolean,
    actionLabel: String?,
    shape: RoundedCornerShape,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    GroupCard(shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(
                icon = if (done) Icons.Rounded.Check else icon,
                containerColor = when {
                    done -> scheme.primaryContainer
                    danger -> scheme.errorContainer
                    else -> scheme.surfaceContainerHighest
                },
                contentColor = when {
                    done -> scheme.onPrimaryContainer
                    danger -> scheme.onErrorContainer
                    else -> scheme.onSurfaceVariant
                },
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (actionLabel != null) {
                FilledTonalButton(
                    onClick = onClick,
                    shape = CircleShape,
                    colors = if (danger) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = scheme.errorContainer,
                            contentColor = scheme.onErrorContainer,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ToggleGroupRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shape: RoundedCornerShape,
) {
    val scheme = MaterialTheme.colorScheme
    GroupCard(shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(icon)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SliderGroupRow(
    icon: ImageVector,
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    shape: RoundedCornerShape,
    steps: Int = 0,
) {
    val scheme = MaterialTheme.colorScheme
    GroupCard(shape = shape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(icon)
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StatusChip(
                label = valueLabel,
                containerColor = scheme.surfaceContainerHighest,
                contentColor = scheme.onSurface,
            )
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
