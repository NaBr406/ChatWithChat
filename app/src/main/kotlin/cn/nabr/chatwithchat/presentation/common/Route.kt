package cn.nabr.chatwithchat.presentation.common

object Route {

    const val SETUP_ROUTE = "setup_route"
    const val SETUP_PLATFORM_LIST = "setup_platform_list"
    const val SETUP_PLATFORM_TYPE = "setup_platform_type"
    const val SETUP_PLATFORM_WIZARD = "setup_platform_wizard"
    const val SETUP_COMPLETE = "setup_complete"

    const val CHAT_LIST = "chat_list"
    const val CHAT_ROOM = "chat_room/{chatRoomId}?enabled={enabledPlatforms}&initialQuestion={initialQuestion}&initialModel={initialModel}&initialAttachments={initialAttachments}&initialRequestId={initialRequestId}&initialTextSkills={initialTextSkills}"
    const val ATTACHMENT_PREVIEW = "attachment_preview?path={path}"

    const val SETTING_ROUTE = "setting_route"
    const val SETTINGS = "settings"
    const val TOOL_SETTINGS = "tool_settings"
    const val MODEL_MANAGEMENT = "model_management"
    const val ADD_PLATFORM = "add_platform"
    const val PLATFORM_SETTINGS = "platform_settings/{platformUid}"
    const val CONTEXT_STRATEGY_SETTINGS = "context_strategy_settings/{platformUid}"
    const val PLATFORM_HEADERS = "platform_headers/{platformUid}"
    const val ABOUT_PAGE = "about"
    const val LICENSE = "license"
    const val MEMORY = "memory"
    const val MEMORY_EXPORT = "memory_export"
    const val STICKER_LIBRARY = "sticker_library"
    const val SKILLS = "skills"
    const val SCHEDULED_TASKS = "scheduled_tasks"
    const val MCP_SERVERS = "mcp_servers"
    const val DEVELOPER_DEBUG = "developer_debug"
    const val PROMPT_TRACE_DEBUG = "prompt_trace_debug"
    const val MEMORY_MAINTENANCE_FAILURES_DEBUG = "memory_maintenance_failures_debug"
    const val VISUAL_ASSET_DEBUG = "visual_asset_debug"

    const val MIGRATE_V2 = "migrate_v2"
}
