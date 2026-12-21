package kaist.iclab.mobiletracker.di.phone

import kaist.iclab.mobiletracker.db.obx.PhoneSensorStore
import kaist.iclab.mobiletracker.db.obx.SensorStores
import kaist.iclab.mobiletracker.db.obx.WebAppLogStore
import kaist.iclab.mobiletracker.di.SensorDescriptor
import kaist.iclab.mobiletracker.di.buildAllSensorDescriptors
import kaist.iclab.mobiletracker.repository.PhoneSensorRepository
import kaist.iclab.mobiletracker.repository.PhoneSensorRepositoryImpl
import kaist.iclab.mobiletracker.repository.handlers.SensorDataHandlerRegistry
import kaist.iclab.mobiletracker.repository.handlers.WebAppLogDataHandler
import kaist.iclab.mobiletracker.services.SyncTimestampService

import kaist.iclab.mobiletracker.services.supabase.SupabaseBatchUploader
import kaist.iclab.mobiletracker.services.upload.SensorDataUploader
import kaist.iclab.mobiletracker.services.upload.cold.ColdStorageUploader
import kaist.iclab.mobiletracker.services.upload.handlers.SensorUploadHandlerRegistry
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

val uploadModule = module {
    single { SyncTimestampService(context = androidContext()) }

    single<List<SensorDescriptor<*>>> {
        buildAllSensorDescriptors(get<SensorStores>())
    }


    single<SensorDataHandlerRegistry> {
        // Webapp logs ride alongside the descriptor-driven sensors here (Data screen
        // listing/records/delete), but are hand-written — see WebAppLogDataHandler's doc comment
        // for why it can't be a SensorDescriptor entry.
        SensorDataHandlerRegistry(
            get<List<SensorDescriptor<*>>>().map { it.toDataHandler() } +
                    WebAppLogDataHandler(get<WebAppLogStore>())
        )
    }

    single<Map<String, PhoneSensorStore<*>>>(named("sensorDataStorages")) {
        get<List<SensorDescriptor<*>>>()
            .mapNotNull { desc -> desc.toPhoneSensorStore()?.let { desc.sensorId to it } }
            .toMap()
    }

    single<PhoneSensorRepository> {
        PhoneSensorRepositoryImpl(
            sensorDataStorages = get<Map<String, PhoneSensorStore<*>>>(named("sensorDataStorages")),
            supabaseHelper = get()
        )
    }


    single { SupabaseBatchUploader(supabaseHelper = get()) }

    single<SensorUploadHandlerRegistry> {
        val supabase = get<SupabaseBatchUploader>()
        SensorUploadHandlerRegistry(get<List<SensorDescriptor<*>>>().map {
            it.toUploadHandler(
                supabase
            )
        })
    }

    single {
        ColdStorageUploader(
            supabaseHelper = get(),
            syncTimestampService = get(),
            descriptors = get<List<SensorDescriptor<*>>>()
        )
    }

    single {
        SensorDataUploader(
            handlerRegistry = get(),
            supabaseHelper = get(),
            syncTimestampService = get(),
            campaignSensorRepository = get(),
            coldStorageUploader = get()
        )
    }
}
