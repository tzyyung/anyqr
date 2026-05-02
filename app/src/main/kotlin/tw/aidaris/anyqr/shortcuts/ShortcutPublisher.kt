package tw.aidaris.anyqr.shortcuts

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import tw.aidaris.anyqr.R
import tw.aidaris.anyqr.data.db.TagDao
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ShortcutPublisher @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val tagDao: TagDao,
) {
    suspend fun publishTopTags() {
        val tags = tagDao.observeAll().first()
        val counts = tagDao.observeScanCounts().first().associate { it.tagId to it.scanCount }
        val top = tags
            .sortedByDescending { counts[it.id] ?: 0 }
            .take(4)

        val shortcuts = top.mapIndexed { idx, tag ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("anyqr://tag/${tag.id}")).apply {
                setPackage(ctx.packageName)
            }
            ShortcutInfoCompat.Builder(ctx, "tag-${tag.id}")
                .setShortLabel(tag.name)
                .setLongLabel(tag.name)
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_shortcut_tag))
                .setIntent(intent)
                .setRank(idx)
                .build()
        }
        ShortcutManagerCompat.setDynamicShortcuts(ctx, shortcuts)
    }
}
