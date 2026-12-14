package com.cadence.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cadence.app.CadenceApp
import com.cadence.app.domain.AppLockStatus
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.LockReason
import com.cadence.app.domain.formatDurationClock
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.service.CadenceAccessibilityService
import com.cadence.app.ui.components.AppIconView
import com.cadence.app.ui.components.CadenceCard
import com.cadence.app.ui.components.CadenceIcons
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.CadenceTheme
import com.cadence.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.delay

/**
 * Calm, minimal full-screen lock UI launched when a block ends,
 * cooldown is active, daily limit is reached, schedule is active, or Lock Now is on.
 */
class BlockActivity : ComponentActivity() {

    private data class BlockPayload(
        val targetPackage: String,
        val reason: LockReason,
        val detail: String,
        val unlockAtEpochMs: Long?,
        val canEmergency: Boolean,
        val remainingPasses: Int
    )

    private val payloadState = mutableStateOf<BlockPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goHomeAndFinish()
            }
        })

        payloadState.value = parsePayload(intent)
        val container = (application as CadenceApp).container

        setContent {
            val payload = payloadState.value ?: return@setContent
            val appLabel = remember(payload.targetPackage) {
                container.installedApps.getAppLabel(payload.targetPackage)
            }
            val todayUsage = remember(payload) {
                container.sessionEngine.getDailyUsage(payload.targetPackage)
            }
            val emergencyExtSec = container.currentSettingsSnapshot.defaultEmergencyExtensionSec
            val themeMode = container.currentSettingsSnapshot.themeMode

            val darkTheme = when (themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            CadenceTheme(darkTheme = darkTheme) {
                BlockScreen(
                    packageName = payload.targetPackage,
                    appLabel = appLabel,
                    reason = payload.reason,
                    detail = payload.detail,
                    unlockAtEpochMs = payload.unlockAtEpochMs,
                    usedTodaySec = todayUsage.totalForegroundSec,
                    blocksCompleted = todayUsage.blocksCompleted,
                    canEmergencyUnlock = payload.canEmergency,
                    remainingPasses = payload.remainingPasses,
                    emergencyExtensionSec = emergencyExtSec,
                    onGoHome = { goHomeAndFinish() },
                    onEmergencyUnlockConfirmed = {
                        if (container.sessionEngine.grantEmergencyUnlock(payload.targetPackage)) {
                            container.reminderManager.vibrateLockConfirmation()
                            finish()
                        }
                    },
                    onCountdownFinished = { finish() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        payloadState.value = parsePayload(intent)
    }

    private fun parsePayload(intent: Intent?): BlockPayload {
        val targetPackage = intent?.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val reasonName = intent?.getStringExtra(EXTRA_REASON)
        val reason = LockReason.entries.firstOrNull { it.name == reasonName } ?: LockReason.COOLDOWN
        val detail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty()
        val unlockAtEpochMs = intent?.getLongExtra(EXTRA_UNLOCK_AT, 0L)?.takeIf { it > 0L }
        val canEmergency = intent?.getBooleanExtra(EXTRA_CAN_EMERGENCY, false) ?: false
        val remainingPasses = intent?.getIntExtra(EXTRA_PASSES, 0) ?: 0
        return BlockPayload(
            targetPackage = targetPackage,
            reason = reason,
            detail = detail,
            unlockAtEpochMs = unlockAtEpochMs,
            canEmergency = canEmergency,
            remainingPasses = remainingPasses
        )
    }

    private fun goHomeAndFinish() {
        val service = CadenceAccessibilityService.current()
        if (service != null) {
            service.goHome()
        } else {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        }
        finish()
    }

    companion object {
        private const val EXTRA_PACKAGE = "extra_package"
        private const val EXTRA_REASON = "extra_reason"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_UNLOCK_AT = "extra_unlock_at"
        private const val EXTRA_CAN_EMERGENCY = "extra_can_emergency"
        private const val EXTRA_PASSES = "extra_passes"

        fun createIntent(context: Context, packageName: String, status: AppLockStatus): Intent =
            Intent(context, BlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_REASON, status.reason?.name ?: LockReason.COOLDOWN.name)
                putExtra(EXTRA_DETAIL, status.detailLabel)
                putExtra(EXTRA_UNLOCK_AT, status.unlockAtEpochMs ?: 0L)
                putExtra(EXTRA_CAN_EMERGENCY, status.canEmergencyUnlock)
                putExtra(EXTRA_PASSES, status.remainingEmergencyPasses)
            }
    }
}

@Composable
private fun BlockScreen(
    packageName: String,
    appLabel: String,
    reason: LockReason,
    detail: String,
    unlockAtEpochMs: Long?,
    usedTodaySec: Int,
    blocksCompleted: Int,
    canEmergencyUnlock: Boolean,
    remainingPasses: Int,
    emergencyExtensionSec: Int,
    onGoHome: () -> Unit,
    onEmergencyUnlockConfirmed: () -> Unit,
    onCountdownFinished: () -> Unit
) {
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(unlockAtEpochMs) {
        if (unlockAtEpochMs != null) {
            while (true) {
                nowMs = System.currentTimeMillis()
                if (nowMs >= unlockAtEpochMs) {
                    onCountdownFinished()
                    break
                }
                delay(1000L)
            }
        }
    }

    val remainingSec = unlockAtEpochMs?.let { ((it - nowMs) / 1000L).toInt().coerceAtLeast(0) }

    val (accent, badgeIcon) = when (reason) {
        LockReason.LOCK_NOW -> CadenceColors.Indigo to Icons.Rounded.Lock
        LockReason.SCHEDULE -> CadenceColors.Violet to CadenceIcons.Schedule
        LockReason.COOLDOWN -> CadenceColors.Amber to CadenceIcons.HourglassFilled
        LockReason.DAILY_LIMIT -> CadenceColors.Coral to CadenceIcons.HourglassFilled
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width / 2f, size.height * 0.28f),
                        radius = size.width * 0.72f
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "CADENCE",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.2.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(modifier = Modifier.size(76.dp)) {
                        AppIconView(
                            packageName = packageName,
                            size = 70.dp,
                            modifier = Modifier.align(Alignment.Center)
                        )
                        Surface(
                            modifier = Modifier
                                .size(26.dp)
                                .align(Alignment.BottomEnd),
                            shape = CircleShape,
                            color = accent,
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.background)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = badgeIcon,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )

                    val headingTitle = if (reason == LockReason.COOLDOWN && unlockAtEpochMs == null) {
                        "Session block complete"
                    } else {
                        reason.title
                    }
                    Text(
                        text = headingTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )

                    if (detail.isNotBlank()) {
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    if (remainingSec != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        CadenceCard(cornerRadius = 22.dp) {
                            Column(
                                modifier = Modifier.padding(horizontal = 36.dp, vertical = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "UNLOCKS IN",
                                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = formatDurationClock(remainingSec),
                                    style = MaterialTheme.typography.displaySmall.copy(
                                        fontSize = 44.sp,
                                        lineHeight = 50.sp
                                    ).merge(TabularNumStyle),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Text(
                        text = "Used ${formatDurationShort(usedTodaySec)} today · $blocksCompleted block${if (blocksCompleted == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall.merge(TabularNumStyle),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onGoHome),
                        shape = RoundedCornerShape(50),
                        color = CadenceColors.Obsidian,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Home,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Go Home",
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                        }
                    }

                    if (canEmergencyUnlock && remainingPasses > 0) {
                        HoldToUnlockControl(
                            holdDurationMs = 10_000L,
                            accentColor = accent,
                            label = "Hold 10s for +${formatDurationShort(emergencyExtensionSec)} ($remainingPasses pass${if (remainingPasses == 1) "" else "es"} left)",
                            onCompleted = onEmergencyUnlockConfirmed
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HoldToUnlockControl(
    holdDurationMs: Long,
    accentColor: Color,
    label: String,
    onCompleted: () -> Unit
) {
    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val animatedProgress by animateFloatAsState(targetValue = progress, label = "holdProgress")

    LaunchedEffect(holding) {
        if (holding) {
            val stepMs = 50L
            val totalSteps = (holdDurationMs / stepMs).toInt()
            for (step in 1..totalSteps) {
                if (!holding) break
                delay(stepMs)
                progress = step.toFloat() / totalSteps.toFloat()
            }
            if (holding && progress >= 0.99f) {
                holding = false
                onCompleted()
            }
        } else {
            progress = 0f
        }
    }

    val shape = RoundedCornerShape(50)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        holding = true
                        tryAwaitRelease()
                        holding = false
                    }
                )
            },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (holding) accentColor else CadenceColors.cardBorder())
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (animatedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(accentColor.copy(alpha = 0.18f))
                )
            }
            Text(
                text = if (holding) "Keep holding… ${(10 - (progress * 10).toInt()).coerceAtLeast(1)}s" else label,
                style = MaterialTheme.typography.labelLarge,
                color = if (holding) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp)
            )
        }
    }
}
