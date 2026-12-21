package cn.nabr.chatwithchat.presentation.ui.chat

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import cn.nabr.chatwithchat.data.cloud.CloudToolEvent
import cn.nabr.chatwithchat.data.cloud.isBuiltin
import cn.nabr.chatwithchat.data.database.entity.MessageStickerRef
import cn.nabr.chatwithchat.data.sticker.StickerRepository
import cn.nabr.chatwithchat.data.sticker.StickerResolution
import cn.nabr.chatwithchat.data.sticker.toMessageStickerRef
import java.io.InputStream
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

@HiltViewModel
class StickerAssetViewModel @Inject constructor(
    private val stickerRepository: StickerRepository
) : ViewModel(), StickerAssetResolver {
    internal suspend fun cloudSticker(event: CloudToolEvent): MessageStickerRef? {
        if (event.status != "succeeded" || event.name != "send_sticker") return null
        val sticker = event.sticker?.takeIf { it.isBuiltin() } ?: return null
        return try {
            stickerRepository.ensureInitialized()
            val resolved = stickerRepository.resolveEnabledStatic(sticker.stickerId, event.id)
            (resolved as? StickerResolution.Success)?.artifact?.toMessageStickerRef()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun openStickerAsset(assetKey: String): InputStream? = stickerRepository.openAsset(assetKey)
}
