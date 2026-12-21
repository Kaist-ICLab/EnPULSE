package kaist.iclab.mobiletracker

import kaist.iclab.mobiletracker.Constants.Network.SUPABASE_REQUEST_TIMEOUT_MS

/**
 * Centralized constants for the mobile tracker app.
 *
 * This file contains internal app logic constants such as:
 * - Database table names and batch sizes
 * - Shared Preferences keys
 * - Synchronization intervals and network types
 * - Notification channel IDs and names
 * - Internal sensor identifiers used for logic
 *
 * For environment-specific values like Supabase URLs and API keys,
 * see [kaist.iclab.mobiletracker.config.AppConfig].
 */
object Constants {
    /**
     * Database Constants
     */
    object DB {
        const val BUFFER_SIZE = 1000
        const val BATCH_SIZE = 50
        const val FLUSH_INTERVAL_MS = 5000L

        const val OBJECTBOX_MAX_SIZE_KB = 48L * 1024 * 1024 // 48 GB

        // Survey Tables
        const val TABLE_SURVEY = "survey"
        const val TABLE_QUESTION = "survey_question"
        const val TABLE_TRIGGER = "survey_question_trigger"
        const val TABLE_RESPONSE = "survey_question_response"
    }

    /**
     * Shared Preferences Constants
     */
    object Prefs {
        const val PREFS_NAME = "language_preferences"
        const val SYNC_PREFS_NAME = "sync_preferences"
        const val KEY_LANGUAGE = "selected_language"

        // Auto Sync Prefs
        const val KEY_LAST_WATCH_DATA = "last_watch_data"
        const val KEY_LAST_PHONE_SENSOR = "last_phone_sensor"
        const val KEY_LAST_SUCCESSFUL_UPLOAD = "last_successful_upload"
        const val KEY_DATA_COLLECTION_STARTED = "data_collection_started"
        const val KEY_AUTO_SYNC_INTERVAL = "auto_sync_interval"
        const val KEY_AUTO_SYNC_NETWORK = "auto_sync_network"
        const val KEY_CACHED_USER_UUID = "cached_user_uuid"
    }

    /**
     * Auto Sync Configuration Constants
     */
    object AutoSync {
        const val CHECK_INTERVAL_MS = 60 * 1000L // 1 minute

        // Intervals
        const val INTERVAL_NONE = 0L
        const val INTERVAL_5_MIN = 5L * 60 * 1000
        const val INTERVAL_30_MIN = 30L * 60 * 1000
        const val INTERVAL_60_MIN = 60L * 60 * 1000
        const val INTERVAL_2_HOUR = 2L * 60 * 60 * 1000
        const val INTERVAL_6_HOUR = 6L * 60 * 60 * 1000
        const val INTERVAL_12_HOUR = 12L * 60 * 60 * 1000

        // Network Types
        const val NETWORK_WIFI_MOBILE = 0
        const val NETWORK_WIFI_ONLY = 1
        const val NETWORK_MOBILE_ONLY = 2
    }

    /**
     * Network Constants
     */
    object Network {
        /** Timeout for Supabase operations (e.g., edge function calls, DB queries) */
        const val SUPABASE_REQUEST_TIMEOUT_MS = 60_000L

        /** Max records per batch to avoid HTTP timeouts on large uploads */
        const val UPLOAD_BATCH_SIZE = 500

        /**
         * Timeout for `Auth.awaitInitialization()`, which otherwise suspends forever if
         * [SessionStatus][io.github.jan.supabase.auth.status.SessionStatus] gets stuck at
         * `Initializing` — normally only cleared by the app coming back to the foreground. Outside
         * this timeout, that call sits outside [SUPABASE_REQUEST_TIMEOUT_MS]'s protection entirely,
         * which is what let one sensor's upload wedge every sensor queued after it.
         */
        const val AUTH_AWAIT_INITIALIZATION_TIMEOUT_MS = 30_000L

        /**
         * How many separate upload cycles must fail at the exact same spot with a decisive server
         * rejection (RLS/constraint/malformed payload — see [kaist.iclab.mobiletracker.repository.AppError.ServerRejected])
         * before that record is isolated and skipped, so it can't block everything captured after
         * it forever. See [kaist.iclab.mobiletracker.services.upload.SensorDataUploader].
         */
        const val QUARANTINE_AFTER_FAILED_UPLOAD_CYCLES = 3
    }

    /**
     * Cold storage: raw sensor rows uploaded as gzipped CSV files to Supabase Storage, one manifest
     * row per file. See [kaist.iclab.mobiletracker.services.upload.cold.ColdStorageUploader].
     */
    object ColdStorage {
        const val BUCKET = "sensor-data"
        const val MANIFEST_TABLE = "cold_storage_file"

        /**
         * A partial chunk (below [kaist.iclab.mobiletracker.db.obx.SensorCsvReader]'s size caps) is
         * only uploaded once its oldest row is at least this old, so slow sensors produce a file per
         * hour instead of one per sync.
         */
        const val PARTIAL_CHUNK_MIN_AGE_MS = 60 * 60 * 1000L
    }

    /**
     * Notification Constants
     */
    object Notification {
        // Data Upload Channel — foreground service used by BOTH "Upload Now" and auto-sync's
        // actual upload work (see kaist.iclab.mobiletracker.services.upload.DataUploadService)
        const val CHANNEL_ID_DATA_UPLOAD = "data_upload_channel"
        const val CHANNEL_NAME_DATA_UPLOAD = "Data Upload"
        const val ID_DATA_UPLOAD_PROGRESS = 1001
        const val ID_DATA_UPLOAD_RESULT = 1002

        // Progress channel — separate from the one above and deliberately IMPORTANCE_LOW. The
        // progress notification is re-posted once per upload batch, and on a DEFAULT-importance
        // channel every one of those updates re-alerts (sound + heads-up), so a long upload rang
        // continuously. A new channel id is needed rather than lowering the existing one: the
        // system ignores importance changes to a channel that already exists on the device.
        const val CHANNEL_ID_DATA_UPLOAD_PROGRESS = "data_upload_progress_channel"
        const val CHANNEL_NAME_DATA_UPLOAD_PROGRESS = "Data Upload Progress"

        // Auto Sync Channel — AutoSyncService's own persistent "running" notification, required
        // since it's a real foreground service. Distinct from the Data Upload channel above:
        // this one just says auto-sync is active; per-cycle success/failure comes from
        // DataUploadService's result notification instead.
        const val CHANNEL_ID_AUTO_SYNC = "auto_sync_channel"
        const val CHANNEL_NAME_AUTO_SYNC = "Auto Sync Notifications"
        const val ID_AUTO_SYNC_ACTIVE = 1003

        // Shown when collection could not start or restart and has stopped.
        const val CHANNEL_ID_COLLECTION_STOPPED = "collection_stopped_channel"
        const val CHANNEL_NAME_COLLECTION_STOPPED = "Data Collection Status"
        const val ID_COLLECTION_STOPPED = 1004

        // Survey Notifications
        const val ID_SURVEY_BASE = 2000
        const val CHANNEL_ID_SURVEY = "survey_channel"
        const val CHANNEL_ID_SURVEY_TRIGGER = "survey_trigger_channel"
        const val CHANNEL_NAME_SURVEY_TRIGGER = "Survey Triggers"

        // Notifications posted by a trigger's notification action. One shared channel.
        const val CHANNEL_ID_GENERIC_TRIGGER = "generic_trigger_channel"
        const val CHANNEL_NAME_GENERIC_TRIGGER = "Trigger Notifications"
    }

    /**
     * Sensor Identifiers
     */
    object SensorId {
        const val HEART_RATE = "HeartRate"
        const val ACCELEROMETER = "Accelerometer"
        const val EDA = "EDA"
        const val PPG = "PPG"
        const val SKIN_TEMPERATURE = "SkinTemperature"
        const val LOCATION = "Location"
        const val ECG = "ECG"
        const val IMU = "IMU"
        const val GESTURE = "Gesture"
        const val STRESS = "Stress"
        const val VAD = "VAD"
    }

    /**
     * Language Constants
     */
    object Language {
        const val ENGLISH = "en"
        const val KOREAN = "ko"
    }

    /**
     * Trigger Constants
     */
    object Trigger {
        /**
         * Broadcast action id used by the Dashboard's "open webapp" trigger preset. Recognized by
         * [kaist.iclab.mobiletracker.trigger.PhoneTriggerActionHandler] and routed to
         * [kaist.iclab.mobiletracker.webapp.WebAppTriggerHandler.launch] directly instead of a
         * real `context.sendBroadcast()`, since no receiver is registered for it — this is a
         * dashboard authoring convention, not an actual Android broadcast contract. Must match
         * the watch's `Constants.Trigger.ACTION_OPEN_WEBAPP` string value exactly.
         */
        const val ACTION_OPEN_WEBAPP = "kaist.iclab.mobiletracker.OPEN_WEBAPP"
    }
}
