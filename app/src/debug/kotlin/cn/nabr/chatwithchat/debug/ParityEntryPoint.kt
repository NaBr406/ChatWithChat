package cn.nabr.chatwithchat.debug

import cn.nabr.chatwithchat.data.repository.ChatRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ParityEntryPoint {
    fun windows(): cn.nabr.chatwithchat.data.datastore.ContextWindowOverrideStore
    fun directChat(): ChatRepository
}
