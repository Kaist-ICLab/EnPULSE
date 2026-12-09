package kaist.iclab.tracker.benchmark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Ends a run once its duration is up.
 *
 * Declared in the manifest rather than registered at runtime on purpose. A receiver registered
 * with `Context.registerReceiver` only exists while the process is running, so when the system
 * freezes the process — which Wear OS does within minutes of the screen going off — the alarm
 * has nothing to deliver to and waits in the queue. The run then stays open until something
 * else wakes the process, which in practice meant the wearer turning the screen on: one run
 * scheduled for an hour stayed open for ten and took the battery down to 1%.
 *
 * A manifest receiver lets the system start the process to deliver the broadcast, so the run
 * ends close to its deadline whether or not anything else woke the app. Delivery to a frozen
 * process can still be delayed, so this bounds the overrun rather than removing it.
 *
 * [BenchmarkRecorder.init] has already run by the time this fires, because the Application
 * calls it in onCreate and that happens before any component of a fresh process.
 */
class BenchmarkDeadlineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        BenchmarkRecorder.onDeadlineAlarm()
    }
}
