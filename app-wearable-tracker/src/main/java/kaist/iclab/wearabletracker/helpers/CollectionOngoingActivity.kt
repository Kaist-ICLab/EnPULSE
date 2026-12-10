package kaist.iclab.wearabletracker.helpers

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import kaist.iclab.wearabletracker.MainActivity
import kaist.iclab.wearabletracker.R

/**
 * Marks the collection notification as a Wear OS ongoing activity, so the watch shows EnPULSE
 * as running (watch face indicator and recents) the way it does for a workout.
 *
 * Being tested as a way to keep Samsung's screen-off freezer (Freecess) from freezing the app,
 * which stops Samsung Health deliveries and loses data.
 */
object CollectionOngoingActivity {
    fun apply(context: Context, builder: NotificationCompat.Builder, notificationId: Int) {
        val touchIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        builder.setCategory(NotificationCompat.CATEGORY_WORKOUT)

        OngoingActivity.Builder(context, notificationId, builder)
            .setStaticIcon(R.drawable.ic_launcher_foreground)
            .setTouchIntent(touchIntent)
            .setStatus(
                Status.Builder()
                    .addTemplate(context.getString(R.string.notification_title))
                    .build()
            )
            .build()
            .apply(context)
    }
}
