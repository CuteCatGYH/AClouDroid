package app.acloudroid.qwq.feature.reminders.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.R
import app.acloudroid.qwq.ui.theme.IClouDroidTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen lock-screen alarm Activity shown for strong-alarm Reminders.
 * Allows completing, snoozing (15 min), or dismissing the alarm directly over the lock screen.
 */
class ReminderAlarmActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureLockScreenWindow()

        val recordName = intent.getStringExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME).orEmpty()
        val triggerAtMs = intent.getLongExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, System.currentTimeMillis())
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val notes = intent.getStringExtra(EXTRA_NOTES).orEmpty()
        val listName = intent.getStringExtra(EXTRA_LIST_NAME).orEmpty()

        val appSettings = (applicationContext as IClouDroidApp).container.appSettings

        setContent {
            val themeMode by appSettings.themeMode.collectAsStateWithLifecycle()
            val dynamicColor by appSettings.useDynamicColor.collectAsStateWithLifecycle()
            val palette by appSettings.colorPalette.collectAsStateWithLifecycle()
            val customSeed by appSettings.customThemeColor.collectAsStateWithLifecycle()
            val uiStyle by appSettings.uiStyle.collectAsStateWithLifecycle()

            IClouDroidTheme(
                themeMode = themeMode,
                dynamicColor = dynamicColor,
                colorPalette = palette,
                customSeedArgb = customSeed,
                uiStyle = uiStyle,
            ) {
                ReminderAlarmScreen(
                    title = title,
                    notes = notes,
                    listName = listName,
                    onComplete = {
                        dispatchActionAndFinish(ReminderAlarmActionReceiver.ACTION_COMPLETE, recordName, triggerAtMs)
                    },
                    onSnooze15m = {
                        dispatchActionAndFinish(ReminderAlarmActionReceiver.ACTION_SNOOZE_15M, recordName, triggerAtMs)
                    },
                    onDismiss = {
                        dispatchActionAndFinish(ReminderAlarmActionReceiver.ACTION_DISMISS, recordName, triggerAtMs)
                    },
                )
            }
        }
    }

    private fun configureLockScreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            km?.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun dispatchActionAndFinish(action: String, recordName: String, triggerAtMs: Long) {
        ReminderAlarmService.stop(this)
        val broadcast = Intent(this, ReminderAlarmActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderAlarmScheduler.EXTRA_REMINDER_RECORD_NAME, recordName)
            putExtra(ReminderAlarmScheduler.EXTRA_TRIGGER_AT_MS, triggerAtMs)
        }
        sendBroadcast(broadcast)
        finish()
    }

    companion object {
        const val EXTRA_TITLE = "extra_alarm_title"
        const val EXTRA_NOTES = "extra_alarm_notes"
        const val EXTRA_LIST_NAME = "extra_alarm_list_name"
    }
}

@Composable
private fun ReminderAlarmScreen(
    title: String,
    notes: String,
    listName: String,
    onComplete: () -> Unit,
    onSnooze15m: () -> Unit,
    onDismiss: () -> Unit,
) {
    val timeText = remember {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }
    val dateText = remember {
        SimpleDateFormat("M月d日 EEEE", Locale.getDefault()).format(Date())
    }
    val pulseTransition = rememberInfiniteTransition(label = "alarm_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(20.dp))
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .graphicsLayer {
                            scaleX = pulseScale
                            scaleY = pulseScale
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Alarm,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(44.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
                Text(
                    text = timeText,
                    fontSize = 60.sp,
                    fontWeight = FontWeight.Light,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (listName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = listName,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Text(
                    text = title.ifBlank { stringResource(R.string.reminders_untitled) },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (notes.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = notes,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = onComplete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    )
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.reminders_action_complete),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalButton(
                        onClick = onSnooze15m,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(text = stringResource(R.string.reminders_action_snooze_15m))
                    }
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(6.dp))
                        Text(text = stringResource(R.string.reminders_action_dismiss))
                    }
                }
            }
        }
    }
}
