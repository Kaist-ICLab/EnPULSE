package kaist.iclab.tracker.permission

import android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import kaist.iclab.tracker.listener.AccessibilityListener
import kaist.iclab.tracker.listener.NotificationListener

/**
 * The permissions Android does not grant through a runtime dialog. Each is read from a different
 * system service and turned on in a different settings screen, so unlike runtime permissions
 * they have nothing in common but the shape of the answer.
 *
 * They live apart from [AndroidPermissionManager] because none of them needs anything the
 * manager holds: a [Context] is enough to answer both "is it granted" and "where does the user
 * turn it on". The manager keeps the parts that do need its state -- the activity to launch
 * from, and the tracking of what has already been asked for.
 */

internal fun packageUsageStatsState(context: Context): PermissionState {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= 36) {
        // checkOpNoThrow replaced unsafeCheckOpNoThrow, which is deprecated from API 36.
        appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
    } else {
        @Suppress("DEPRECATION")
        appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
    }
    return if (mode == AppOpsManager.MODE_ALLOWED) {
        PermissionState.GRANTED
    } else {
        PermissionState.NOT_REQUESTED
    }
}

/**
 * Granted only when the service is both listed in the secure setting and actually running:
 * the setting survives the service being killed, so on its own it can claim access the app
 * does not have.
 */
internal fun bindAccessibilityServiceState(context: Context): PermissionState {
    val accessibility =
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return PermissionState.NOT_REQUESTED

    val fullServiceName =
        "${context.packageName}/${AccessibilityListener::class.java.canonicalName}$${AccessibilityListener.AccessibilityServiceAdaptor::class.simpleName}"

    val listed = TextUtils.split(enabled, ":").contains(fullServiceName)
    val running = accessibility.getEnabledAccessibilityServiceList(FEEDBACK_ALL_MASK)
        .any { it.id == fullServiceName }

    return if (listed && running) PermissionState.GRANTED else PermissionState.NOT_REQUESTED
}

internal fun bindNotificationListenerServiceState(context: Context): PermissionState {
    val notifications =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val component = ComponentName(
        context,
        NotificationListener.NotificationListenerServiceAdaptor::class.java
    )
    return if (notifications.isNotificationListenerAccessGranted(component)) {
        PermissionState.GRANTED
    } else {
        PermissionState.NOT_REQUESTED
    }
}

/** Always granted below Android 12, where exact alarms needed no permission. */
internal fun scheduleExactAlarmState(context: Context): PermissionState {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return PermissionState.GRANTED
    val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    return if (alarms.canScheduleExactAlarms()) {
        PermissionState.GRANTED
    } else {
        PermissionState.NOT_REQUESTED
    }
}

internal fun ignoreBatteryOptimizationsState(context: Context): PermissionState {
    val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    return if (power.isIgnoringBatteryOptimizations(context.packageName)) {
        PermissionState.GRANTED
    } else {
        PermissionState.NOT_REQUESTED
    }
}

internal fun usageAccessSettingsIntent(context: Context): Intent =
    Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }

internal fun scheduleExactAlarmIntent(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
        data = Uri.fromParts("package", context.packageName, null)
    }

/** The app's own settings page, used as the fallback when nothing more specific fits. */
internal fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
