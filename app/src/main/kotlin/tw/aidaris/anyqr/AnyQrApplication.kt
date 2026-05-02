package tw.aidaris.anyqr

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tw.aidaris.anyqr.data.prefs.SettingsStore
import tw.aidaris.anyqr.data.repo.TagRepository
import javax.inject.Inject

@HiltAndroidApp
class AnyQrApplication : Application() {
    @Inject lateinit var tagRepository: TagRepository
    @Inject lateinit var settingsStore: SettingsStore

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            if (!settingsStore.isSeededFlow.first()) {
                tagRepository.seedDefaultsIfEmpty()
                settingsStore.markSeeded()
            }
        }
    }
}
