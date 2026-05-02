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
import tw.aidaris.anyqr.shortcuts.ShortcutPublisher
import javax.inject.Inject

@HiltAndroidApp
class AnyQrApplication : Application() {
    @Inject lateinit var tagRepository: TagRepository
    @Inject lateinit var settingsStore: SettingsStore
    @Inject lateinit var shortcutPublisher: ShortcutPublisher

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            // Always check; seedDefaultsIfEmpty is itself idempotent (count > 0 guard).
            // We can't gate this on a preference because Room's destructive migration wipes
            // the tags table while DataStore prefs persist.
            tagRepository.seedDefaultsIfEmpty()
            runCatching { shortcutPublisher.publishTopTags() }
        }
    }
}
