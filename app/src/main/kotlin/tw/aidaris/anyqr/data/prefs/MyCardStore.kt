package tw.aidaris.anyqr.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tw.aidaris.anyqr.data.encode.VCard
import javax.inject.Inject
import javax.inject.Singleton

private val Context.myCardStore by preferencesDataStore("anyqr_mycard")

@Singleton
class MyCardStore @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val name = stringPreferencesKey("name")
    private val org = stringPreferencesKey("org")
    private val title = stringPreferencesKey("title")
    private val phone = stringPreferencesKey("phone")
    private val email = stringPreferencesKey("email")
    private val website = stringPreferencesKey("website")
    private val address = stringPreferencesKey("address")

    val card: Flow<VCard> = ctx.myCardStore.data.map { p ->
        VCard(
            name = p[name].orEmpty(),
            org = p[org].orEmpty().ifBlank { null },
            title = p[title].orEmpty().ifBlank { null },
            phone = p[phone].orEmpty().ifBlank { null },
            email = p[email].orEmpty().ifBlank { null },
            website = p[website].orEmpty().ifBlank { null },
            address = p[address].orEmpty().ifBlank { null },
        )
    }

    suspend fun save(card: VCard) {
        ctx.myCardStore.edit { p ->
            p[name] = card.name
            p[org] = card.org.orEmpty()
            p[title] = card.title.orEmpty()
            p[phone] = card.phone.orEmpty()
            p[email] = card.email.orEmpty()
            p[website] = card.website.orEmpty()
            p[address] = card.address.orEmpty()
        }
    }
}
