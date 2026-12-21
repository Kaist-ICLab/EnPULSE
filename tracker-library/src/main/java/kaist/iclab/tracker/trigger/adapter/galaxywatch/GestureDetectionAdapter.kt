package kaist.iclab.tracker.trigger.adapter.galaxywatch

import kaist.iclab.tracker.sensor.galaxywatch.GestureSensor
import kaist.iclab.tracker.trigger.adapter.SensorDetectionAdapter
import kaist.iclab.tracker.trigger.state.DetectionStateTracker

/**
 * Bridges [GestureSensor] output to the trigger engine's detection state model.
 *
 * Listens to gesture classification results and maps `classIndex` to the
 * corresponding label from [GestureSensor.LABELS] (19 classes).
 *
 * Available labels:
 * "Brushing Hair", "Chopping", "Clapping", "Drill In Use", "Drinking",
 * "Grating", "Hammering", "Knocking", "Pouring Pitcher", "Sanding",
 * "Scratching", "Screwing", "Toothbrushing", "Twisting Jar", "Vacuum In Use",
 * "Washing Utensils", "Washing Hands", "Wiping With Rag", "Other"
 *
 * The sound-defined activities the old IMU+audio model had ("Alarm Clock", "Blender In Use",
 * "Coughing", "Hair Dryer In Use", "Laughing", "Microwave", "Shaver In Use", "Toilet Flushing")
 * are now reported as "Other".
 *
 * Condition JSON usage:
 * ```json
 * { "type": "detection", "sensor": "gesture", "value": "Drinking" }
 * ```
 */
class GestureDetectionAdapter(
    private val gestureSensor: GestureSensor,
    private val tracker: DetectionStateTracker
) : SensorDetectionAdapter {

    override val sensorName: String = "gesture"

    private val listener: (GestureSensor.Entity) -> Unit = { entity ->
        val label = GestureSensor.LABELS.getOrElse(entity.classIndex) { "Other" }
        tracker.updateState(sensorName, label, entity.timestamp)
    }

    override fun start() {
        gestureSensor.addListener(listener)
    }

    override fun stop() {
        gestureSensor.removeListener(listener)
    }
}
