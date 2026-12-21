package kaist.iclab.tracker.sensor.galaxywatch

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BackHand
import kaist.iclab.tracker.R
import kaist.iclab.tracker.permission.PermissionManager
import kaist.iclab.tracker.sensor.core.BaseSensor
import kaist.iclab.tracker.sensor.core.SensorConfig
import kaist.iclab.tracker.sensor.core.SensorEntity
import kaist.iclab.tracker.sensor.core.SensorState
import kaist.iclab.tracker.sensor.galaxywatch.gesture.FloatRingBuffer
import kaist.iclab.tracker.sensor.galaxywatch.gesture.GestureEventDetector
import kaist.iclab.tracker.sensor.galaxywatch.gesture.loadModelFile
import kaist.iclab.tracker.storage.core.StateStorage
import kotlinx.serialization.Serializable
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * On-watch activity recognition from the IMU alone, in two stages:
 *
 * 1. An IMU event detector ([GestureEventDetector]) watches a rolling 3 s window and decides when an activity
 *    starts and ends (hysteresis on a smoothed probability).
 * 2. While an activity is ongoing, a 1D-CNN classifies the latest 2 s of IMU every
 *    [Config.classificationIntervalMillis]. When the activity ends, the per-window predictions are
 *    majority-voted into one [Entity].
 *
 * The classifier is the SaMOSA "M2" CNN replacement baseline from the
 * EnPULSE-verification-and-improvement repository (results/week3/m2_m3_samosa/m2): input
 * `(1, 100, 6)` = 100 frames at 50 Hz of acc XYZ (m/s²) + gyro XYZ (rad/s), z-scored with the
 * training-participant statistics below; output 19 logits over the D1-1 label set, where the
 * eight sound-defined SaMOSA activities are folded into `Other`. It replaces the previous
 * IMU+audio fusion model, so this sensor no longer uses the microphone.
 */
class GestureSensor(
    private val context: Context,
    permissionManager: PermissionManager,
    configStorage: StateStorage<Config>,
    stateStorage: StateStorage<SensorState>,
    private val imuSensor: IMUSensor,
) : BaseSensor<GestureSensor.Config, GestureSensor.Entity>(
    permissionManager,
    configStorage,
    stateStorage,
    Config::class,
    Entity::class,
    titleResId = R.string.sensor_gesture,
    descriptionResId = R.string.sensor_desc_gesture,
    icon = Icons.Default.BackHand
) {
    companion object {
        private const val CHANNELS = 6
        private const val EVENT_WINDOW_FRAMES = 150
        private const val CLASSIFIER_WINDOW_FRAMES = 100
        private const val PROBABILITY_SCALE = 1000

        private const val CLASSIFIER_MODEL = "gesture/samosa_m2_cnn.tflite"

        /** D1-1 label order (evaluation_index 0..18) the CNN was trained on. */
        val LABELS = listOf(
            "Brushing Hair",
            "Chopping",
            "Clapping",
            "Drill In Use",
            "Drinking",
            "Grating",
            "Hammering",
            "Knocking",
            "Pouring Pitcher",
            "Sanding",
            "Scratching",
            "Screwing",
            "Toothbrushing",
            "Twisting Jar",
            "Vacuum In Use",
            "Washing Utensils",
            "Washing Hands",
            "Wiping With Rag",
            "Other",
        )
        private val NUM_CLASSES = LABELS.size

        // Event detector input normalization (min-max scaling, then z-score).
        private val NORM_P_MAX = floatArrayOf(5.679449f, -2.147220f, 7.097475f, 0.524282f, 0.322827f, 0.323170f)
        private val NORM_P_MIN = floatArrayOf(-5.338194f, -8.850697f, -1.813361f, -0.526405f, -0.307250f, -0.342115f)
        private val NORM_P_MEAN = floatArrayOf(0.425053f, -5.287797f, 2.476576f, -0.017834f, -0.004427f, -0.020158f)
        private val NORM_P_STD = floatArrayOf(5.883963f, 4.776786f, 5.469956f, 1.504210f, 0.813269f, 0.856229f)

        // CNN z-score normalization (m2/normalization_train_only.npz).
        private val CNN_MEAN = floatArrayOf(0.46870455f, -5.3539338f, 2.738805f, -0.017200477f, -0.006386256f, -0.028795335f)
        private val CNN_STD = floatArrayOf(5.8399177f, 4.692777f, 5.29747f, 1.4522898f, 0.7890654f, 0.85983855f)
    }

    @Serializable
    data class Config(
        val thresholdHigh: Float = 0.7f,
        val thresholdLow: Float = 0.5f,
        val interpreterThreads: Int = 2,
        /** Time between CNN windows during an activity; 1 s matches the 50-frame training hop. */
        val classificationIntervalMillis: Long = 1_000L,
    ) : SensorConfig

    @Serializable
    data class Entity(
        val received: Long,
        val timestamp: Long,
        val classIndex: Int,
        val score: Int,
        val probabilities: List<Int>,
    ) : SensorEntity()

    override val id: String = "Gesture"
    override val permissions: Array<String> get() = imuSensor.permissions
    override val foregroundServiceTypes: Array<Int> get() = imuSensor.foregroundServiceTypes

    private val classifierWindow = ArrayDeque<IMUSensor.Entity>(CLASSIFIER_WINDOW_FRAMES)
    private val eventWindow = ArrayDeque<IMUSensor.Entity>(EVENT_WINDOW_FRAMES)
    private val movingAvgWindow = FloatRingBuffer(100)
    private val dataLock = Any()

    // Guards classifier: inference runs on the IMU thread, close() on the stopping thread, and
    // closing a TFLite interpreter mid-inference is a native crash.
    private val classifierLock = Any()

    private var classifier: CnnClassifier? = null
    private var eventDetector: GestureEventDetector? = null
    private var eventActive = false
    private var lastClassificationTimestamp = Long.MIN_VALUE
    private val classVoteCounts = IntArray(NUM_CLASSES)
    private val probabilitySums = FloatArray(NUM_CLASSES)
    private var predictionCount = 0

    private var ownsImuSensor = false

    private val imuListener: (IMUSensor.Entity) -> Unit = { entity ->
        handleImuEntity(entity)
    }

    override fun init() {
        super.init()
        imuSensor.init()
    }

    override fun onStart() {
        val threads = configStateFlow.value.interpreterThreads
        synchronized(classifierLock) {
            classifier = CnnClassifier(context, threads)
        }
        synchronized(dataLock) {
            eventDetector = GestureEventDetector(context, threads)
            resetWindows()
            resetEventAggregation()
        }
        eventActive = false

        imuSensor.addListener(imuListener)

        if (imuSensor.sensorStateFlow.value.flag == SensorState.FLAG.DISABLED) {
            imuSensor.enable()
        }
        if (imuSensor.sensorStateFlow.value.flag != SensorState.FLAG.RUNNING) {
            ownsImuSensor = true
            imuSensor.start()
        } else {
            ownsImuSensor = false
        }
    }

    override fun onStop() {
        imuSensor.removeListener(imuListener)

        if (ownsImuSensor && imuSensor.sensorStateFlow.value.flag == SensorState.FLAG.RUNNING) {
            imuSensor.stop()
        }
        ownsImuSensor = false

        eventActive = false
        synchronized(dataLock) {
            resetWindows()
            resetEventAggregation()
            eventDetector?.close()
            eventDetector = null
        }
        synchronized(classifierLock) {
            classifier?.close()
            classifier = null
        }
    }

    private fun handleImuEntity(entity: IMUSensor.Entity) {
        val config = configStateFlow.value
        val detectionInput = synchronized(dataLock) {
            if (eventWindow.size == EVENT_WINDOW_FRAMES) eventWindow.removeFirst()
            eventWindow.addLast(entity)
            if (classifierWindow.size == CLASSIFIER_WINDOW_FRAMES) classifierWindow.removeFirst()
            classifierWindow.addLast(entity)

            if (eventWindow.size < EVENT_WINDOW_FRAMES) return
            flatten(eventWindow).also { normalizeForDetector(it) }
        }

        val detectedNow = synchronized(dataLock) {
            val probability = eventDetector?.run(detectionInput) ?: return
            movingAvgWindow.write(probability)
            val smoothed = movingAvgWindow.getAvg()
            when {
                smoothed >= config.thresholdHigh -> true
                smoothed < config.thresholdLow -> false
                else -> eventActive
            }
        }

        if (detectedNow != eventActive) {
            eventActive = detectedNow
            if (eventActive) {
                synchronized(dataLock) {
                    resetEventAggregation()
                    lastClassificationTimestamp = Long.MIN_VALUE
                }
            } else {
                emitAggregatedEvent(entity.timestamp)
                synchronized(dataLock) { resetEventAggregation() }
                return
            }
        }

        if (eventActive) maybeClassify(entity.timestamp, config.classificationIntervalMillis)
    }

    private fun maybeClassify(timestamp: Long, intervalMillis: Long) {
        val input = synchronized(dataLock) {
            if (classifierWindow.size < CLASSIFIER_WINDOW_FRAMES) return
            val interval = intervalMillis.coerceAtLeast(0L)
            if (lastClassificationTimestamp != Long.MIN_VALUE &&
                timestamp - lastClassificationTimestamp < interval
            ) {
                return
            }
            lastClassificationTimestamp = timestamp
            flatten(classifierWindow).also { normalizeForClassifier(it) }
        }

        val probabilities = synchronized(classifierLock) {
            classifier?.run(input)
        } ?: return
        val classIndex = probabilities.indices.maxByOrNull { probabilities[it] } ?: return
        synchronized(dataLock) {
            classVoteCounts[classIndex] += 1
            for (index in probabilities.indices) {
                probabilitySums[index] += probabilities[index]
            }
            predictionCount += 1
        }
    }

    private fun emitAggregatedEvent(timestamp: Long) {
        val (classIndex, averaged) = synchronized(dataLock) {
            if (predictionCount == 0) return
            val votedIndex = classVoteCounts.indices.maxByOrNull { classVoteCounts[it] } ?: return
            votedIndex to FloatArray(NUM_CLASSES) { probabilitySums[it] / predictionCount }
        }
        val probabilities = scaleProbabilitiesToThousand(averaged)
        val entity = Entity(
            received = System.currentTimeMillis(),
            timestamp = timestamp,
            classIndex = classIndex,
            score = probabilities.getOrElse(classIndex) { -1 },
            probabilities = probabilities
        )
        listeners.forEach { it.invoke(entity) }
    }

    private fun resetWindows() {
        classifierWindow.clear()
        eventWindow.clear()
        movingAvgWindow.clear()
        lastClassificationTimestamp = Long.MIN_VALUE
    }

    private fun resetEventAggregation() {
        classVoteCounts.fill(0)
        probabilitySums.fill(0f)
        predictionCount = 0
    }

    private fun flatten(frames: Collection<IMUSensor.Entity>): FloatArray {
        val out = FloatArray(frames.size * CHANNELS)
        var offset = 0
        frames.forEach { frame ->
            out[offset++] = frame.accX
            out[offset++] = frame.accY
            out[offset++] = frame.accZ
            out[offset++] = frame.gyroX
            out[offset++] = frame.gyroY
            out[offset++] = frame.gyroZ
        }
        return out
    }

    private fun normalizeForDetector(buffer: FloatArray) {
        for (index in buffer.indices) {
            val channel = index % CHANNELS
            val step1 = 1f + (buffer[index] - NORM_P_MAX[channel]) * 2f / (NORM_P_MAX[channel] - NORM_P_MIN[channel])
            buffer[index] = (step1 - NORM_P_MEAN[channel]) / NORM_P_STD[channel]
        }
    }

    private fun normalizeForClassifier(buffer: FloatArray) {
        for (index in buffer.indices) {
            val channel = index % CHANNELS
            buffer[index] = (buffer[index] - CNN_MEAN[channel]) / CNN_STD[channel]
        }
    }

    private fun scaleProbabilitiesToThousand(probabilities: FloatArray): List<Int> {
        val total = probabilities.sum().takeIf { it > 0f } ?: return List(probabilities.size) { 0 }
        val scaled = probabilities.map { (it / total) * PROBABILITY_SCALE }
        val base = scaled.map { kotlin.math.floor(it).toInt() }.toMutableList()
        var remaining = PROBABILITY_SCALE - base.sum()

        scaled.withIndex()
            .sortedByDescending { it.value - kotlin.math.floor(it.value) }
            .forEach { indexedValue ->
                if (remaining <= 0) return@forEach
                base[indexedValue.index] += 1
                remaining -= 1
            }

        return base
    }

    private class CnnClassifier(context: Context, numThreads: Int) {
        private val interpreter = Interpreter(
            loadModelFile(context, CLASSIFIER_MODEL),
            Interpreter.Options().apply {
                setNumThreads(numThreads)
                setUseXNNPACK(true)
            }
        )
        private val inputBuffer = ByteBuffer
            .allocateDirect(CLASSIFIER_WINDOW_FRAMES * CHANNELS * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        private val outputBuffer = ByteBuffer
            .allocateDirect(NUM_CLASSES * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
        private val logits = FloatArray(NUM_CLASSES)

        init {
            val input = interpreter.getInputTensor(0)
            val output = interpreter.getOutputTensor(0)
            require(input.shape().contentEquals(intArrayOf(1, CLASSIFIER_WINDOW_FRAMES, CHANNELS)) &&
                input.dataType() == DataType.FLOAT32
            ) { "Unexpected gesture CNN input: ${input.shape().contentToString()} ${input.dataType()}" }
            require(output.shape().contentEquals(intArrayOf(1, NUM_CLASSES)) &&
                output.dataType() == DataType.FLOAT32
            ) { "Unexpected gesture CNN output: ${output.shape().contentToString()} ${output.dataType()}" }
        }

        /** Returns softmax probabilities; the model itself outputs logits. */
        fun run(window: FloatArray): FloatArray {
            inputBuffer.rewind()
            inputBuffer.asFloatBuffer().put(window)
            outputBuffer.rewind()
            interpreter.run(inputBuffer, outputBuffer)
            outputBuffer.rewind()
            outputBuffer.asFloatBuffer().get(logits)
            return softmax(logits)
        }

        fun close() = interpreter.close()

        private fun softmax(values: FloatArray): FloatArray {
            val max = values.max()
            val out = FloatArray(values.size) { kotlin.math.exp(values[it] - max) }
            val sum = out.sum()
            for (index in out.indices) out[index] /= sum
            return out
        }
    }
}
