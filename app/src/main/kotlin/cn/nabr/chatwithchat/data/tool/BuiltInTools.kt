package cn.nabr.chatwithchat.data.tool

import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.database.dao.MessageV2Dao
import cn.nabr.chatwithchat.data.sticker.StickerRepository
import cn.nabr.chatwithchat.data.memory.InMemoryMemoryProposalStore
import cn.nabr.chatwithchat.data.memory.MemoryProposalStore
import cn.nabr.chatwithchat.data.websearch.WebPageExtractor
import cn.nabr.chatwithchat.data.websearch.WebSearchRepository
import cn.nabr.chatwithchat.data.visual.VisualAssetRepository

class BuiltInTools(
    private val webSearchRepository: WebSearchRepository,
    private val webPageExtractor: WebPageExtractor,
    private val deviceLocationReader: DeviceLocationReader = UnavailableDeviceLocationReader,
    private val scheduleEventLauncher: ScheduleEventLauncher = UnavailableScheduleEventLauncher,
    private val alarmLauncher: AlarmLauncher = UnavailableAlarmLauncher,
    private val stickerRepository: StickerRepository? = null,
    private val memoryProposalStore: MemoryProposalStore = InMemoryMemoryProposalStore(),
    private val visualAssetRepository: VisualAssetRepository? = null,
    private val askUserQuestionBroker: AskUserQuestionBroker = AskUserQuestionBroker(),
    private val chatRoomDao: ChatRoomV2Dao? = null,
    private val messageDao: MessageV2Dao? = null,
    private val includeMemoryProposalTool: Boolean = true
) {
    fun providers(): List<ToolProvider> = buildList {
        add(WebSearchToolProvider(webSearchRepository))
        add(FetchUrlToolProvider(webPageExtractor))
        add(CurrentDateTimeToolProvider())
        add(DeviceLocationToolProvider(deviceLocationReader))
        add(AddScheduleToolProvider(scheduleEventLauncher))
        add(SetAlarmToolProvider(alarmLauncher))
        if (includeMemoryProposalTool) add(ProposeMemoryChangeToolProvider(memoryProposalStore))
        add(AskUserQuestionToolProvider(askUserQuestionBroker))
        if (chatRoomDao != null && messageDao != null) {
            add(SearchConversationsToolProvider(chatRoomDao))
            add(ReadConversationsToolProvider(chatRoomDao, messageDao))
        }
        stickerRepository?.let { repository ->
            add(SearchStickersToolProvider(repository))
            add(SendStickerToolProvider(repository))
        }
        visualAssetRepository?.let { repository ->
            add(ListVisualAssetsToolProvider(repository))
            add(ViewImageToolProvider(repository))
        }
    }

    fun registry(): ToolRegistry = ToolRegistry(providers())
}
