package kaist.iclab.wearabletracker.db.entity

import io.objectbox.annotation.Entity

@Entity
class VADEntity : WatchBaseEntity, CsvSerializable {
    var isSpeech: Boolean = false
    var speechProbability: Float = 0f
    var inferenceTimeMs: Float = 0f

    constructor() : super()

    constructor(
        received: Long,
        timestamp: Long,
        isSpeech: Boolean,
        speechProbability: Float,
        inferenceTimeMs: Float
    ) : super() {
        initBase(received, timestamp)
        this.isSpeech = isSpeech
        this.speechProbability = speechProbability
        this.inferenceTimeMs = inferenceTimeMs
    }

    override fun csvHeader(): String =
        "eventId,received,timestamp,isSpeech,speechProbability,inferenceTimeMs"

    override fun toCsvRow(): String =
        "$eventId,$received,$timestamp,$isSpeech,$speechProbability,$inferenceTimeMs"
}
