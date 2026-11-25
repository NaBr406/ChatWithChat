package cn.nabr.chatwithchat.data.tool

import javax.inject.Inject

data class ToolEnablementOverrides(
    val enabledToolNames: Set<String> = emptySet(),
    val disabledToolNames: Set<String> = emptySet()
) {
    fun withOverride(toolName: String, enabled: Boolean): ToolEnablementOverrides {
        val normalizedName = toolName.trim()
        if (normalizedName.isBlank()) return this

        return if (enabled) {
            copy(
                enabledToolNames = enabledToolNames + normalizedName,
                disabledToolNames = disabledToolNames - normalizedName
            )
        } else {
            copy(
                enabledToolNames = enabledToolNames - normalizedName,
                disabledToolNames = disabledToolNames + normalizedName
            )
        }
    }
}

data class ResolvedToolCatalogEntry(
    val catalogEntry: ToolCatalogEntry,
    val isEnabled: Boolean
)

class ToolEnablementResolver @Inject constructor() {
    fun resolve(
        catalog: List<ToolCatalogEntry>,
        overrides: ToolEnablementOverrides,
        automaticStickerRepliesEnabled: Boolean = true,
        memoryEnabled: Boolean = false
    ): List<ResolvedToolCatalogEntry> = catalog.map { entry ->
        ResolvedToolCatalogEntry(
            catalogEntry = entry,
            isEnabled = isEnabled(entry, overrides, automaticStickerRepliesEnabled, memoryEnabled)
        )
    }

    fun enabledToolNames(
        catalog: List<ToolCatalogEntry>,
        overrides: ToolEnablementOverrides,
        automaticStickerRepliesEnabled: Boolean = true,
        memoryEnabled: Boolean = false
    ): Set<String> = resolve(catalog, overrides, automaticStickerRepliesEnabled, memoryEnabled)
        .filter { entry -> entry.isEnabled }
        .map { entry -> entry.catalogEntry.definition.name }
        .toSet()

    fun isEnabled(
        entry: ToolCatalogEntry,
        overrides: ToolEnablementOverrides,
        automaticStickerRepliesEnabled: Boolean = true,
        memoryEnabled: Boolean = false
    ): Boolean {
        val toolName = entry.definition.name
        return when {
            entry.settings.enablementGroup == ToolEnablementGroup.Memory -> memoryEnabled
            entry.settings.enablementGroup == ToolEnablementGroup.AutomaticStickerReplies &&
                !automaticStickerRepliesEnabled -> false
            !entry.settings.userOverrideAllowed ->
                entry.settings.defaultEnabled && entry.isSafeForDefaultEnablement()
            toolName in overrides.disabledToolNames -> false
            toolName in overrides.enabledToolNames -> true
            else -> entry.settings.defaultEnabled && entry.isSafeForDefaultEnablement()
        }
    }
}

private fun ToolCatalogEntry.isSafeForDefaultEnablement(): Boolean {
    if (settings.isSensitive || permissionRequirements.isNotEmpty()) return false
    if (securityPolicy.approvalPolicy == ToolApprovalPolicy.REQUIRE_EACH_CALL) {
        return securityPolicy.effect == ToolEffect.LOCAL_WRITE &&
            (definition.name == ChatTaskAction.CREATE.toolName || definition.name == ChatTaskAction.UPDATE.toolName)
    }
    if (securityPolicy.approvalPolicy != ToolApprovalPolicy.NOT_REQUIRED) return false
    return when (securityPolicy.effect) {
        ToolEffect.READ_ONLY_PUBLIC, ToolEffect.INTERNAL_STATE -> true
        ToolEffect.READ_ONLY_PRIVATE ->
            settings.defaultEnabled &&
                (settings.enablementGroup == ToolEnablementGroup.AutomaticStickerReplies || settings.allowDefaultReadOnlyPrivate)
        else -> false
    }
}
