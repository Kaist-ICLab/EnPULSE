package kaist.iclab.tracker.sensor.galaxywatch.gesture

import java.util.Arrays

internal class FloatRingBuffer(private val capacity: Int) {
    private val buffer = FloatArray(capacity)
    private var head = 0
    private var size = 0
    private var sum = 0f

    fun write(value: Float) {
        if (size == capacity) {
            sum -= buffer[head]
        }
        sum += value
        buffer[head] = value
        head = (head + 1) % capacity
        if (size < capacity) size++
    }

    fun clear() {
        head = 0
        size = 0
        sum = 0f
        Arrays.fill(buffer, 0f)
    }

    fun getAvg(): Float = if (size == 0) 0f else sum / size
}
