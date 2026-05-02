package tw.aidaris.anyqr.data.duplicate

import tw.aidaris.anyqr.data.repo.ScanRepository
import tw.aidaris.anyqr.data.repo.TagRepository
import java.time.Clock
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DuplicateDetector @Inject constructor(
    private val scanRepo: ScanRepository,
    private val tagRepo: TagRepository,
) {
    var clock: Clock = Clock.systemUTC()

    /** Returns true if `rawText` was already scanned in `tagId` within the tag's window. */
    suspend fun isDuplicate(rawText: String, tagId: UUID): Boolean {
        val tag = tagRepo.byId(tagId) ?: return false
        return when (val w = tag.duplicateWindowSeconds) {
            0 -> false
            -1 -> scanRepo.isRecentDuplicate(tagId, rawText, Instant.EPOCH)
            else -> scanRepo.isRecentDuplicate(
                tagId, rawText, Instant.now(clock).minusSeconds(w.toLong())
            )
        }
    }
}
