package cn.nabr.chatwithchat.data.cloud

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountSyncAccountStore @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("account-sync-v1", Context.MODE_PRIVATE)

    @Synchronized
    fun current(): String? = preferences.getString(KEY_ACCOUNT, null)

    @Synchronized
    fun set(accountKey: String) { preferences.edit { putString(KEY_ACCOUNT, accountKey) } }

    @Synchronized
    fun clear(accountKey: String? = null) {
        if (accountKey == null || current() == accountKey) preferences.edit { remove(KEY_ACCOUNT) }
    }

    private companion object { const val KEY_ACCOUNT = "account_key" }
}

