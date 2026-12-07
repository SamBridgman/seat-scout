package edu.bu.seatscout

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

internal fun Context.studyPreferences() = getSharedPreferences("study-plans", Context.MODE_PRIVATE)
internal fun Context.studyPlan(kind: String) = StudyPlan.decode(studyPreferences().getString(kind, null))

@Composable
internal fun rememberStudyPlan(kind: String): State<StudyPlan?> {
    val context = LocalContext.current
    val state = remember(context, kind) { mutableStateOf(context.studyPlan(kind)) }
    DisposableEffect(context, kind) {
        val preferences = context.studyPreferences()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == kind) state.value = context.studyPlan(kind)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        state.value = context.studyPlan(kind)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

internal fun Context.setStudyPlan(kind: String, plan: StudyPlan?) {
    if (studyPlan(kind) == plan) return
    studyPreferences().edit().putString(kind, plan?.encode()).apply()
    scheduleStudyReminder(kind, plan)
    val update = PutDataMapRequest.create(STUDY_PLAN_PATH).apply {
        for (slot in listOf(CLASS_PLAN, TRANSIT_PLAN)) dataMap.putString(slot, studyPlan(slot)?.encode().orEmpty())
    }
    Wearable.getDataClient(this).putDataItem(update.asPutDataRequest().setUrgent())
}

private fun Context.scheduleStudyReminder(kind: String, plan: StudyPlan?) {
    val alarms = getSystemService(AlarmManager::class.java)
    val alarm = PendingIntent.getBroadcast(this, 0,
        Intent(this, StudyReminderReceiver::class.java).setAction(kind),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    alarms.cancel(alarm)
    val now = System.currentTimeMillis()
    if (plan?.reminder != true || plan.endsAt <= now || plan.leaveAt <= now) return
    val canScheduleExact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
    if (canScheduleExact) {
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.leaveAt, alarm)
            return
        } catch (_: SecurityException) {
            // Special access can be revoked between the check and the call.
        }
    }
    alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.leaveAt, alarm)
}

class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.action
        if (kind != CLASS_PLAN && kind != TRANSIT_PLAN) {
            if (kind == Intent.ACTION_BOOT_COMPLETED ||
                kind == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) {
                for (slot in listOf(CLASS_PLAN, TRANSIT_PLAN)) context.scheduleStudyReminder(slot, context.studyPlan(slot))
            }
            return
        }
        val plan = context.studyPlan(kind) ?: return
        val now = System.currentTimeMillis()
        if (!plan.reminder || now < plan.leaveAt || now >= plan.endsAt) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val notifications = context.getSystemService(NotificationManager::class.java)
        val channel = "leave-reminders"
        if (Build.VERSION.SDK_INT >= 26)
            notifications.createNotificationChannel(NotificationChannel(channel, "Study reminders", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).setAction("edu.bu.seatscout.OPEN_REMINDER")
                .setData(Uri.Builder().scheme("seatscout").authority(kind)
                    .appendPath(plan.areaId.ifBlank { "map" }).build())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(kind.hashCode(), NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Time to leave")
            .setContentText(plan.title)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

@Composable
internal fun StudyReminderControl(plan: StudyPlan, onUpdate: (StudyPlan) -> Unit) {
    val context = LocalContext.current
    var pendingPermission by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        pendingPermission = !granted
        if (granted && plan.leaveAt > System.currentTimeMillis()) onUpdate(plan.copy(reminder = true))
    }
    TextButton(
        enabled = plan.reminder || plan.leaveAt > System.currentTimeMillis(),
        onClick = {
            if (plan.reminder) onUpdate(plan.copy(reminder = false))
            else if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else if (NotificationManagerCompat.from(context).areNotificationsEnabled()) onUpdate(plan.copy(reminder = true))
            else pendingPermission = true
        }
    ) { Text(if (plan.reminder) "Cancel leave reminder" else "Remind me to leave") }
    if (pendingPermission) Muted("Allow Seat Scout notifications to receive a leave reminder.")
    if (plan.reminder && Build.VERSION.SDK_INT >= 31 &&
        !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
        Muted("Android may deliver this reminder late.")
        TextButton(onClick = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:${context.packageName}")))
            }
        }) { Text("Allow precise reminders") }
    }
}
