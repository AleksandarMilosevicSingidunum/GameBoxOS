@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.gamebox.os.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import android.view.KeyEvent
import android.view.InputDevice
import android.view.MotionEvent
import com.gamebox.os.data.AppContainer
import com.gamebox.os.domain.GameId
import com.gamebox.os.navigation.GameBoxNavigationRequest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

@Composable
fun GameBoxApp(
    container: AppContainer,
    navigationRequest: GameBoxNavigationRequest? = null,
    initialDestinationOverride: String = Destination.HOME.name,
    onDestinationSelected: ((String) -> Unit)? = null,
    externalDisplayOverride: Boolean = false,
    externalDisplayBottomInsetPx: Int = 0,
    hostWindowHasFocus: Boolean = true,
    textInputExitRequest: Int = 0,
) {
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val repository = container.gameRepository
    val gameLaunchController = container.gameLaunchController
    val settingsRepository = container.settingsRepository
    val games by repository.observeGames().collectAsState()
    val appSettings by settingsRepository.settings.collectAsState(
        initial = com.gamebox.os.settings.GameBoxSettings()
    )
    val context = LocalContext.current
    val remoteInputView = LocalView.current
    val hostActivity = LocalActivity.current
    val browserDownloadStore = remember(context) {
        (context.applicationContext as com.gamebox.os.GameBoxApplication).browserDownloadStore
    }
    val browserDownloadRecords by browserDownloadStore.records.collectAsState()
    val downloadJobs by container.downloadRepository.observeJobs().collectAsState()
    val downloadActivityCount = remember(downloadJobs, browserDownloadRecords) {
        downloadActivityCount(
            remoteStatuses = downloadJobs.map { it.status },
            browserStatuses = browserDownloadRecords.map { it.status },
        )
    }
    val allowDeveloperOptions = LocalContext.current.applicationInfo.flags and
        android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    val hostDisplayId = hostActivity?.window?.decorView?.display?.displayId
        ?: LocalView.current.display?.displayId
    // External HDMI/Desktop-mode surfaces are the living-room target even when
    // the OEM reports them with the phone's high-density dp configuration.
    val externalDisplay = externalDisplayOverride || (hostDisplayId != null &&
        hostDisplayId != android.view.Display.DEFAULT_DISPLAY
        )
    val externalDisplayBottomInset = externalDisplayBottomInsetDp(
        externalDisplay = externalDisplay,
        bottomInsetPx = externalDisplayBottomInsetPx,
        density = androidx.compose.ui.platform.LocalDensity.current.density,
    ).dp
    val runtimeDeviceStatus = rememberRuntimeDeviceStatus()
    val controllerActions = remember { ControllerActionRegistry() }
    val appScope = rememberCoroutineScope()
    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showQuickActions by remember { mutableStateOf(false) }
    var showSystemStatus by remember { mutableStateOf(false) }
    var focusStoreSearchOnEnter by remember { mutableStateOf(false) }
    val remoteTextOwner = remember { Any() }
    val remotePointerPosition = remember { mutableStateOf<Offset?>(null) }
    var remoteTextEntryAvailable by remember { mutableStateOf(false) }
    var remoteTextRequestId by remember { mutableStateOf(0) }
    var remoteTextInputRequest by remember { mutableStateOf<RemoteTextInputRequest?>(null) }
    val remoteCommands = remember {
        MutableSharedFlow<com.gamebox.os.companion.CompanionRemoteCommand>(extraBufferCapacity = 32)
    }
    val hostLifecycle = (hostActivity as? LifecycleOwner)?.lifecycle
    var hostResumed by remember(hostLifecycle) {
        mutableStateOf(hostLifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true)
    }
    DisposableEffect(hostLifecycle) {
        if (hostLifecycle == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> hostResumed = true
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> hostResumed = false
                    else -> Unit
                }
            }
            hostLifecycle.addObserver(observer)
            hostResumed = hostLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            onDispose { hostLifecycle.removeObserver(observer) }
        }
    }
    DisposableEffect(remoteTextOwner, remoteCommands, externalDisplay) {
        com.gamebox.os.companion.CompanionRemoteCommandBus.register(
            remoteTextOwner,
            externalDisplay,
            remoteCommands,
        )
        onDispose { com.gamebox.os.companion.CompanionRemoteCommandBus.unregister(remoteTextOwner) }
    }
    SideEffect {
        com.gamebox.os.companion.CompanionRemoteCommandBus.setHostState(
            remoteTextOwner,
            hostResumed,
            remoteTextEntryAvailable,
        )
    }
    val selectedTabFocusRequester = remember { FocusRequester() }
    val uiState = rememberGameBoxUiState(initialDestinationOverride)
    val destination = runCatching { Destination.valueOf(uiState.destination) }
        .getOrDefault(Destination.HOME)
    fun openDestination(target: Destination) {
        if (onDestinationSelected != null) onDestinationSelected(target.name)
        else uiState.openDestination(target.name)
    }
    val selectedGameId = uiState.selectedGameId?.let(::GameId)
    LaunchedEffect(remoteInputView, remoteCommands) {
        remoteCommands.collect { command ->
            when (command) {
                is com.gamebox.os.companion.CompanionRemoteCommand.Key -> {
                    val now = android.os.SystemClock.uptimeMillis()
                    remoteInputView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, command.keyCode, 0))
                    remoteInputView.dispatchKeyEvent(KeyEvent(now, android.os.SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, command.keyCode, 0))
                }
                com.gamebox.os.companion.CompanionRemoteCommand.Back -> {
                    val now = android.os.SystemClock.uptimeMillis()
                    remoteInputView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0))
                    remoteInputView.dispatchKeyEvent(KeyEvent(now, android.os.SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0))
                }
                is com.gamebox.os.companion.CompanionRemoteCommand.Text -> {
                    remoteTextRequestId += 1
                    remoteTextInputRequest = RemoteTextInputRequest(remoteTextRequestId, command.value)
                }
                com.gamebox.os.companion.CompanionRemoteCommand.Backspace -> {
                    remoteTextRequestId += 1
                    remoteTextInputRequest = RemoteTextInputRequest(remoteTextRequestId, "", backspace = true)
                }
                is com.gamebox.os.companion.CompanionRemoteCommand.MouseMove -> {
                    val width = remoteInputView.width.toFloat()
                    val height = remoteInputView.height.toFloat()
                    if (width > 0f && height > 0f) {
                        val current = remotePointerPosition.value ?: Offset(width / 2f, height / 2f)
                        val next = Offset(
                            (current.x + command.dx).coerceIn(0f, width - 1f),
                            (current.y + command.dy).coerceIn(0f, height - 1f),
                        )
                        remotePointerPosition.value = next
                        val now = android.os.SystemClock.uptimeMillis()
                        remoteInputView.dispatchGenericMotionEvent(
                            MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, next.x, next.y, 0).apply {
                                source = InputDevice.SOURCE_MOUSE
                            },
                        )
                    }
                }
                com.gamebox.os.companion.CompanionRemoteCommand.MouseClick -> remotePointerPosition.value?.let { point ->
                    val downTime = android.os.SystemClock.uptimeMillis()
                    remoteInputView.dispatchTouchEvent(
                        MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, point.x, point.y, 0),
                    )
                    remoteInputView.dispatchTouchEvent(
                        MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, point.x, point.y, 0),
                    )
                }
                com.gamebox.os.companion.CompanionRemoteCommand.MouseHide -> remotePointerPosition.value = null
                com.gamebox.os.companion.CompanionRemoteCommand.Home -> {
                    uiState.clearSelection()
                    openDestination(Destination.HOME)
                }
                com.gamebox.os.companion.CompanionRemoteCommand.GameBox -> {
                    uiState.clearSelection()
                    openDestination(Destination.HOME)
                }
            }
        }
    }
    fun handleBack(): Boolean {
        return controllerActions.dispatchBack {
            when (
            gameBoxBackTarget(
                showQuickActions = showQuickActions,
                showSystemStatus = showSystemStatus,
                showProfileSwitcher = showProfileSwitcher,
                hasSelectedGame = selectedGameId != null,
            )
            ) {
            GameBoxBackTarget.QUICK_ACTIONS -> { showQuickActions = false; true }
            GameBoxBackTarget.SYSTEM_STATUS -> { showSystemStatus = false; true }
            GameBoxBackTarget.PROFILE_SWITCHER -> { showProfileSwitcher = false; true }
            GameBoxBackTarget.GAME_DETAILS -> { uiState.clearSelection(); true }
            GameBoxBackTarget.NONE -> {
                if (destination != Destination.HOME) openDestination(Destination.HOME)
                true
            }
            }
        }
    }
    BackHandler(onBack = { handleBack() })
    val restorableGameId = uiState.restoreFocus(destination.name, games.map { it.id.value })?.let(::GameId)
    val rememberGameFocus: (GameId) -> Unit = { focused ->
        uiState.rememberFocus(destination.name, focused.value, games.map { it.id.value })
    }

    LaunchedEffect(navigationRequest?.requestId) {
        navigationRequest?.let { request ->
            val target = runCatching { Destination.valueOf(request.destination) }
                .getOrDefault(Destination.HOME)
            openDestination(target)
            request.gameId?.let(uiState::openGame)
        }
    }

    LaunchedEffect(textInputExitRequest) {
        if (textInputExitRequest > 0) {
            focusManager.clearFocus(force = true)
            softwareKeyboard?.hide()
        }
    }

    LaunchedEffect(destination, selectedGameId, hostWindowHasFocus) {
        if (!hostWindowHasFocus) return@LaunchedEffect
        if (destination != Destination.SETTINGS &&
            destination != Destination.STORE &&
            destination != Destination.DOWNLOADS &&
            selectedGameId == null
        ) {
            selectedTabFocusRequester.requestFocus()
        }
    }

    fun moveTab(offset: Int) {
        openDestination(destinationAfterPrimaryTabMove(destination, offset))
    }

    BlueprintViewport(
        safeAreaPercent = appSettings.safeAreaPercent,
        reducedMotion = appSettings.reducedMotion,
        uiSoundEffectsEnabled = appSettings.uiSoundEffectsEnabled,
        focusDebugOverlayEnabled = appSettings.focusDebugOverlayEnabled && allowDeveloperOptions,
        controllerActions = controllerActions,
        uiState = uiState,
        runtimeDeviceStatus = runtimeDeviceStatus,
    ) {
    val soundView = LocalView.current
    val uiSoundsEnabled = LocalUiSoundEffects.current
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onGameBoxRootInput(
                soundsEnabled = uiSoundsEnabled,
                playSoundEffect = soundView::playSoundEffect,
                controllerActions = controllerActions,
                movePrimaryTab = ::moveTab,
                openQuickActions = { showQuickActions = true },
                openSystemStatus = { showSystemStatus = true },
                fallbackX = { openDestination(Destination.STORE) },
                fallbackY = { openDestination(Destination.SETTINGS) },
                handleBack = ::handleBack,
            )
    ) {
        val compact = if (externalDisplay) {
            false
        } else {
            shouldUseCompactLayout(
                mode = com.gamebox.os.settings.effectiveDeveloperLayoutMode(
                    appSettings.developerLayoutMode,
                    allowDeveloperOptions,
                ),
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
            )
        }
        BlueprintBackdrop(compact)
        Column(
            Modifier.fillMaxSize()
                // Keep backgrounds full-bleed, but inset controls from persistent OEM
                // taskbar/navigation overlays reported by the external display.
                .externalDisplaySystemOverlayInsets(externalDisplay, externalDisplayBottomInset)
                .padding(
                    start = if (compact) 16.dp else 24.dp,
                    end = if (compact) 16.dp else 24.dp,
                    top = if (compact) 10.dp else 14.dp,
                    // Leave a small breathing gap after any reported system overlay inset.
                    bottom = if (compact) 10.dp else 14.dp,
                )
        ) {
            if (onDestinationSelected == null) {
                TopNav(
                    selected = destination,
                    compact = compact,
                    downloadActivityCount = downloadActivityCount,
                    onSelect = ::openDestination,
                    onSearch = {
                        focusStoreSearchOnEnter = true
                        openDestination(Destination.STORE)
                    },
                    selectedFocusRequester = selectedTabFocusRequester,
                )
            }
            SessionRecoveryBanner(gameLaunchController)
            Spacer(Modifier.height(if (compact) 14.dp else 12.dp))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                GameBoxDestinationContent(
                    container = container,
                    state = GameBoxRouteState(
                        destination = destination,
                        selectedGameId = selectedGameId,
                        games = games,
                        restorableGameId = restorableGameId,
                        rememberGameFocus = rememberGameFocus,
                        compact = compact,
                        uiState = uiState,
                        settings = appSettings,
                        focusStoreSearchOnEnter = focusStoreSearchOnEnter,
                        hostDisplayId = hostDisplayId,
                        externalDisplay = externalDisplay,
                        hostWindowHasFocus = hostWindowHasFocus,
                        remoteTextInputRequest = remoteTextInputRequest,
                        homeDownloadActivity = homeDownloadActivity(downloadJobs, browserDownloadRecords),
                    ),
                    actions = GameBoxRouteActions(
                        openGame = { uiState.openGame(it.id.value) },
                        openDownloads = { openDestination(Destination.DOWNLOADS) },
                        openDestination = ::openDestination,
                        consumeRemoteTextInput = { consumedId ->
                            if (remoteTextInputRequest?.id == consumedId) remoteTextInputRequest = null
                        },
                        onRemoteTextEntryChanged = {
                            remoteTextEntryAvailable = it && destination == Destination.STORE && selectedGameId == null
                        },
                        backFromDetails = uiState::clearSelection,
                        openProfileSwitcher = { showProfileSwitcher = true },
                        requestStoreSearchFocus = { focusStoreSearchOnEnter = true },
                        onSearchFocusHandled = { focusStoreSearchOnEnter = false },
                    ),
                )
            }

            if (!compact) {
                Spacer(Modifier.height(8.dp))
                ControllerFooter(controllerActions.xLabel, controllerActions.yLabel, appSettings.activeProfileName)
            }
        }
        if (showQuickActions) {
            QuickActionsDialog(
                destination = destination,
                xLabel = controllerActions.xLabel,
                yLabel = controllerActions.yLabel,
                onX = {
                    showQuickActions = false
                    if (!controllerActions.invokeX()) openDestination(Destination.STORE)
                },
                onY = {
                    showQuickActions = false
                    if (!controllerActions.invokeY()) openDestination(Destination.SETTINGS)
                },
                onHome = {
                    showQuickActions = false
                    openDestination(Destination.HOME)
                },
                onDownloads = {
                    showQuickActions = false
                    openDestination(Destination.DOWNLOADS)
                },
                onSettings = {
                    showQuickActions = false
                    openDestination(Destination.SETTINGS)
                },
                onDismiss = { showQuickActions = false },
                autoFocusFirstAction = !compact,
            )
        }
        if (showSystemStatus) {
            SystemStatusDialog(onDismiss = { showSystemStatus = false })
        }
        if (showProfileSwitcher) {
            ProfileSwitcherDialog(
                activeProfile = appSettings.activeProfileName,
                onDismiss = { showProfileSwitcher = false },
                onSelect = { profile ->
                    appScope.launch { settingsRepository.setActiveProfileName(profile) }
                    showProfileSwitcher = false
                },
            )
        }
        remotePointerPosition.value?.let { point ->
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(point.x.toInt(), point.y.toInt()),
                properties = PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                Box(
                    Modifier.size(22.dp)
                        .background(Color.White, CircleShape)
                        .border(2.dp, Color(0xFF5A7EFF), CircleShape),
                )
            }
        }
    }
}
}
