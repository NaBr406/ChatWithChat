package cn.nabr.chatwithchat.presentation.ui.main

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import cn.nabr.chatwithchat.data.cloud.MAIN_CLOUD_PROFILE_FILE
import cn.nabr.chatwithchat.data.repository.SettingRepository
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface MainLaunchState {
    data object Loading : MainLaunchState

    data class AccountIntro(val next: MainLaunchDestination) : MainLaunchState
    data class Resolved(val destination: MainLaunchDestination) : MainLaunchState
}

enum class MainLaunchDestination {
    Setup,
    Home,
    Migrate
}

@HiltViewModel
class MainViewModel @Inject constructor(
    private val settingRepository: SettingRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val introMarker = File(context.noBackupFilesDir, "account-intro-v1")
    private val _launchState = MutableStateFlow<MainLaunchState>(initialMainLaunchState())
    val launchState: StateFlow<MainLaunchState> = _launchState.asStateFlow()

    init {
        viewModelScope.launch {
            val platforms = settingRepository.fetchPlatforms()
            val platformV2s = settingRepository.fetchPlatformV2s()
            // Presence only controls navigation, not trust or authentication. Even an invalid
            // saved profile should open normal chat so the existing account UI can repair it.
            val hasCloudProfile = withContext(Dispatchers.IO) {
                File(context.noBackupFilesDir, MAIN_CLOUD_PROFILE_FILE).isFile
            }

            val offered = withContext(Dispatchers.IO) { introMarker.isFile }
            _launchState.value = launchAfterAccountCheck(
                offered,
                resolveLaunchDestination(
                    hasConfiguredLegacyPlatform = platforms.any { it.enabled || it.token != null },
                    hasV2Platforms = platformV2s.isNotEmpty(),
                    hasCloudProfile = hasCloudProfile
                )
            )
        }
    }

    fun finishAccountIntro(signedIn: Boolean) {
        val intro = _launchState.value as? MainLaunchState.AccountIntro ?: return
        _launchState.value = MainLaunchState.Resolved(afterAccountIntro(intro.next, signedIn))
        viewModelScope.launch(Dispatchers.IO) { runCatching { introMarker.createNewFile() } }
    }
}

internal fun launchAfterAccountCheck(offered: Boolean, next: MainLaunchDestination): MainLaunchState =
    if (offered) MainLaunchState.Resolved(next) else MainLaunchState.AccountIntro(next)

internal fun afterAccountIntro(next: MainLaunchDestination, signedIn: Boolean): MainLaunchDestination =
    if (signedIn && next == MainLaunchDestination.Setup) MainLaunchDestination.Home else next

internal fun initialMainLaunchState(): MainLaunchState = MainLaunchState.Loading

internal fun resolveLaunchDestination(
    hasConfiguredLegacyPlatform: Boolean,
    hasV2Platforms: Boolean,
    hasCloudProfile: Boolean = false
): MainLaunchDestination = when {
    hasV2Platforms -> MainLaunchDestination.Home
    hasConfiguredLegacyPlatform -> MainLaunchDestination.Migrate
    hasCloudProfile -> MainLaunchDestination.Home
    else -> MainLaunchDestination.Setup
}
