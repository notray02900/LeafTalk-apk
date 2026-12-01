package com.leaftalk.app.core.webrtc

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.leaftalk.app.core.network.NetworkMonitor
import com.leaftalk.app.core.notifications.CallForegroundService
import com.leaftalk.app.core.notifications.CallNotificationManager
import com.leaftalk.app.data.models.CallDirection
import com.leaftalk.app.data.models.CallOutcome
import com.leaftalk.app.data.models.CallSession
import com.leaftalk.app.data.models.CallStatus
import com.leaftalk.app.data.models.CallType
import com.leaftalk.app.data.models.OnlineStatus
import com.leaftalk.app.data.models.UserPrivateProfile
import com.leaftalk.app.data.models.UserPublicProfile
import com.leaftalk.app.data.repositories.CallHistoryRepository
import com.leaftalk.app.data.repositories.CallSignalingRepository
import com.leaftalk.app.data.repositories.UserRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.VideoSink

data class ActiveCallUiState(
    val callId: String? = null,
    val isIncoming: Boolean = false,
    val isOutgoing: Boolean = false,
    val peerUid: String = "",
    val peerName: String = "",
    val peerLeafId: String = "",
    val peerAvatarUrl: String = "",
    val callType: CallType = CallType.VOICE,
    val status: CallStatus = CallStatus.ENDED,
    val durationSeconds: Long = 0L,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isCameraEnabled: Boolean = true,
    val isFrontCamera: Boolean = true,
    val stats: WebRtcStatsSnapshot = WebRtcStatsSnapshot(),
    val iceInfoSummary: String = "",
    val errorMessage: String? = null
) {
    val hasLiveCallScreen: Boolean
        get() = callId != null && (!isIncoming || status != CallStatus.RINGING)
    val hasIncomingRingingOverlay: Boolean
        get() = callId != null && isIncoming && status == CallStatus.RINGING
}

class CallCoordinator(
    private val context: Context,
    private val currentUserId: String,
    private val userRepository: UserRepository,
    private val signalingRepository: CallSignalingRepository,
    private val historyRepository: CallHistoryRepository,
    private val webRtcEngine: WebRtcEngine,
    private val notificationManager: CallNotificationManager,
    private val networkMonitor: NetworkMonitor
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _callState = MutableStateFlow(ActiveCallUiState())
    val callState: StateFlow<ActiveCallUiState> = _callState.asStateFlow()

    val eglBaseContext: EglBase.Context
        get() = webRtcEngine.eglBase.eglBaseContext

    private var incomingWatcherJob: Job? = null
    private var activeCallDocJob: Job? = null
    private var remoteCandidatesJob: Job? = null
    private var durationTimerJob: Job? = null
    private var statsCollectorJob: Job? = null
    private var networkSwitchJob: Job? = null
    private var ringTimeoutJob: Job? = null

    private val processedCandidateIds = HashSet<String>()
    private val recordedHistoryCallIds = HashSet<String>()
    private var remoteAnswerApplied = false
    private var remoteOfferApplied = false
    private var currentParticipantIds: List<String> = emptyList()
    private var isLocalCaller: Boolean = false

    init {
        startWatchingCallSessions()
        observeNetworkSwitches()
        observeWebRtcStats()
    }

    private fun observeWebRtcStats() {
        statsCollectorJob = scope.launch {
            webRtcEngine.stats.collect { stats ->
                _callState.update { it.copy(stats = stats) }
            }
        }
    }

    private fun observeNetworkSwitches() {
        networkSwitchJob = scope.launch {
            networkMonitor.networkSwitchedEvents.collect { netStatus ->
                val state = _callState.value
                if (state.callId != null && !state.status.isTerminal() && state.status != CallStatus.RINGING && netStatus.isOnline) {
                    Log.i(TAG, "Network switched to ${netStatus.label}, triggering ICE restart")
                    _callState.update { it.copy(status = CallStatus.RECONNECTING) }
                    signalingRepository.updateCallStatus(state.callId, CallStatus.RECONNECTING, state.durationSeconds)
                    webRtcEngine.restartIce()
                    if (isLocalCaller) {
                        webRtcEngine.createOffer(
                            isVideoCall = state.callType == CallType.VIDEO,
                            iceRestart = true,
                            delegate = buildSignalingDelegate(state.callId, true, currentParticipantIds)
                        )
                    }
                }
            }
        }
    }

    private fun startWatchingCallSessions() {
        incomingWatcherJob?.cancel()
        incomingWatcherJob = scope.launch {
            signalingRepository.observeMyCallSessions(currentUserId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing incoming calls: ${error.message}")
                }
                .collect { sessions ->
                    val nowMs = System.currentTimeMillis()
                    for (session in sessions) {
                        val status = CallStatus.fromRaw(session.status)
                        // Expire abandoned ringing sessions past 90s
                        val expiresMs = session.expiresAt?.toDate()?.time
                        if (status == CallStatus.RINGING && expiresMs != null && nowMs > expiresMs) {
                            if (session.receiverId == currentUserId || session.callerId == currentUserId) {
                                handleExpiredSession(session)
                            }
                            continue
                        }

                        // Sync missed/declined/ended history if not yet logged locally
                        if (status.isTerminal() && !recordedHistoryCallIds.contains(session.callId)) {
                            recordHistoryFromSession(session, status)
                        }

                        // Surface incoming ringing call if idle
                        if (session.receiverId == currentUserId &&
                            status == CallStatus.RINGING &&
                            _callState.value.callId == null
                        ) {
                            presentIncomingCall(session)
                        }
                    }
                }
        }
    }

    private suspend fun handleExpiredSession(session: CallSession) {
        signalingRepository.updateCallStatus(session.callId, CallStatus.MISSED, 0L)
        recordHistoryFromSession(session, CallStatus.MISSED)
        signalingRepository.cleanupCallSignaling(session.callId, currentUserId)
    }

    private fun presentIncomingCall(session: CallSession) {
        val callType = CallType.fromRaw(session.callType)
        isLocalCaller = false
        currentParticipantIds = session.participantIds
        remoteAnswerApplied = false
        remoteOfferApplied = false
        processedCandidateIds.clear()

        _callState.value = ActiveCallUiState(
            callId = session.callId,
            isIncoming = true,
            isOutgoing = false,
            peerUid = session.callerId,
            peerName = session.callerName,
            peerLeafId = session.callerLeafId,
            peerAvatarUrl = session.callerAvatarUrl,
            callType = callType,
            status = CallStatus.RINGING,
            isSpeakerOn = callType == CallType.VIDEO,
            isCameraEnabled = callType == CallType.VIDEO
        )

        notificationManager.showIncomingCallNotification(
            callId = session.callId,
            callerName = session.callerName,
            callerLeafId = session.callerLeafId,
            callType = callType
        )
        observeActiveCallDocument(session.callId)
    }

    fun startOutgoingCall(
        callerProfile: UserPrivateProfile,
        receiverProfile: UserPublicProfile,
        callType: CallType
    ) {
        if (_callState.value.callId != null) return
        if (!networkMonitor.status.value.isOnline) {
            _callState.value = ActiveCallUiState(
                errorMessage = "You are offline. Connect to Wi-Fi or mobile data to call."
            )
            return
        }

        scope.launch {
            isLocalCaller = true
            remoteAnswerApplied = false
            remoteOfferApplied = false
            processedCandidateIds.clear()

            val isVideo = callType == CallType.VIDEO
            val tempParticipantIds = listOf(callerProfile.uid, receiverProfile.uid)
            currentParticipantIds = tempParticipantIds

            _callState.value = ActiveCallUiState(
                callId = "pending",
                isIncoming = false,
                isOutgoing = true,
                peerUid = receiverProfile.uid,
                peerName = receiverProfile.displayName,
                peerLeafId = receiverProfile.leafId,
                peerAvatarUrl = receiverProfile.avatarUrl,
                callType = callType,
                status = CallStatus.RINGING,
                isSpeakerOn = isVideo,
                isCameraEnabled = isVideo
            )

            val initSuccess = webRtcEngine.startSession(
                isVideoCall = isVideo,
                delegate = object : WebRtcSignalingDelegate {
                    override fun onLocalOfferCreated(sdp: String) {}
                    override fun onLocalAnswerCreated(sdp: String) {}
                    override fun onLocalIceCandidate(candidate: IceCandidate) {}
                    override fun onIceConnectionStateChanged(newState: PeerConnection.IceConnectionState) {}
                    override fun onCameraError(message: String) {
                        _callState.update { it.copy(errorMessage = message) }
                    }
                }
            )
            if (!initSuccess) {
                endCallInternal(CallStatus.FAILED, "Could not initialize microphone/camera")
                return@launch
            }

            _callState.update { it.copy(iceInfoSummary = webRtcEngine.iceSummary.value) }

            val createResult = signalingRepository.initiateCall(
                caller = callerProfile,
                receiver = receiverProfile,
                callType = callType
            )
            createResult.fold(
                onSuccess = { realCallId ->
                    _callState.update { it.copy(callId = realCallId) }
                    userRepository.updateOnlineStatus(currentUserId, OnlineStatus.IN_CALL)
                    CallForegroundService.start(
                        appContext,
                        realCallId,
                        receiverProfile.displayName,
                        "Calling...",
                        isVideo
                    )
                    observeActiveCallDocument(realCallId)
                    observeRemoteCandidates(realCallId, listenToCallerCandidates = false)

                    val delegate = buildSignalingDelegate(realCallId, true, tempParticipantIds)
                    // Restart session observer with real callId delegate
                    webRtcEngine.releaseSession()
                    val restarted = webRtcEngine.startSession(isVideo, delegate)
                    if (!restarted) {
                        endCallInternal(CallStatus.FAILED, "Media initialization failed")
                        return@fold
                    }
                    webRtcEngine.createOffer(isVideoCall = isVideo, iceRestart = false, delegate = delegate)
                    startRingTimeout(realCallId)
                },
                onFailure = { error ->
                    webRtcEngine.releaseSession()
                    _callState.value = ActiveCallUiState(
                        errorMessage = error.localizedMessage ?: "Failed to initiate call"
                    )
                }
            )
        }
    }

    fun acceptIncomingCall(callIdOverride: String? = null) {
        val targetId = callIdOverride ?: _callState.value.callId ?: return
        scope.launch {
            notificationManager.dismissIncomingCallNotification()
            val session = signalingRepository.getCallSession(targetId).getOrNull()
            if (session == null) {
                _callState.value = ActiveCallUiState(errorMessage = "Call is no longer available")
                return@launch
            }
            val status = CallStatus.fromRaw(session.status)
            if (status.isTerminal()) {
                _callState.value = ActiveCallUiState(errorMessage = "Call already ended")
                return@launch
            }

            isLocalCaller = false
            currentParticipantIds = session.participantIds
            val isVideo = CallType.fromRaw(session.callType) == CallType.VIDEO

            _callState.update {
                it.copy(
                    callId = session.callId,
                    isIncoming = false,
                    isOutgoing = false,
                    peerUid = session.callerId,
                    peerName = session.callerName,
                    peerLeafId = session.callerLeafId,
                    peerAvatarUrl = session.callerAvatarUrl,
                    callType = CallType.fromRaw(session.callType),
                    status = CallStatus.CONNECTING,
                    isSpeakerOn = isVideo,
                    isCameraEnabled = isVideo
                )
            }

            userRepository.updateOnlineStatus(currentUserId, OnlineStatus.IN_CALL)
            CallForegroundService.start(
                appContext,
                session.callId,
                session.callerName,
                "Connecting...",
                isVideo
            )

            val delegate = buildSignalingDelegate(session.callId, false, session.participantIds)
            val started = webRtcEngine.startSession(isVideoCall = isVideo, delegate = delegate)
            if (!started) {
                endCallInternal(CallStatus.FAILED, "Failed to access microphone/camera")
                return@launch
            }
            _callState.update { it.copy(iceInfoSummary = webRtcEngine.iceSummary.value) }

            observeActiveCallDocument(session.callId)
            observeRemoteCandidates(session.callId, listenToCallerCandidates = true)

            val offer = session.sdpOffer
            if (!offer.isNullOrBlank() && !remoteOfferApplied) {
                remoteOfferApplied = true
                webRtcEngine.setRemoteOfferAndCreateAnswer(offer, isVideo, delegate)
            }
        }
    }

    fun declineIncomingCall(callIdOverride: String? = null) {
        val targetId = callIdOverride ?: _callState.value.callId ?: return
        scope.launch {
            notificationManager.dismissIncomingCallNotification()
            signalingRepository.updateCallStatus(targetId, CallStatus.DECLINED, 0L)
            cleanupAfterCall(clearImmediately = true)
        }
    }

    fun endCall() {
        val state = _callState.value
        val callId = state.callId ?: return
        if (callId == "pending") {
            cleanupAfterCall(clearImmediately = true)
            return
        }
        val finalStatus = when {
            state.isOutgoing && state.status == CallStatus.RINGING -> CallStatus.CANCELLED
            else -> CallStatus.ENDED
        }
        scope.launch {
            endCallInternal(finalStatus, null)
        }
    }

    private suspend fun endCallInternal(status: CallStatus, errorMsg: String?) {
        val state = _callState.value
        val callId = state.callId
        notificationManager.dismissIncomingCallNotification()
        if (callId != null && callId != "pending") {
            signalingRepository.updateCallStatus(callId, status, state.durationSeconds)
            signalingRepository.cleanupCallSignaling(callId, currentUserId)
        }
        _callState.update { it.copy(status = status, errorMessage = errorMsg) }
        delay(if (errorMsg == null) 900L else 1800L)
        cleanupAfterCall(clearImmediately = true)
    }

    private fun observeActiveCallDocument(callId: String) {
        activeCallDocJob?.cancel()
        activeCallDocJob = scope.launch {
            signalingRepository.observeCallSession(callId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing call $callId: ${error.message}")
                }
                .collect { session ->
                    if (session == null) {
                        cleanupAfterCall(clearImmediately = true)
                        return@collect
                    }
                    val remoteStatus = CallStatus.fromRaw(session.status)
                    val isVideo = CallType.fromRaw(session.callType) == CallType.VIDEO

                    // Caller applies SDP answer once received
                    if (isLocalCaller && !remoteAnswerApplied && !session.sdpAnswer.isNullOrBlank()) {
                        remoteAnswerApplied = true
                        ringTimeoutJob?.cancel()
                        webRtcEngine.setRemoteAnswer(session.sdpAnswer)
                    }

                    // Receiver applies refreshed SDP offer (initial or ICE restart)
                    if (!isLocalCaller && !session.sdpOffer.isNullOrBlank() && !_callState.value.isIncoming) {
                        if (!remoteOfferApplied || remoteStatus == CallStatus.RECONNECTING) {
                            remoteOfferApplied = true
                            val delegate = buildSignalingDelegate(callId, false, session.participantIds)
                            webRtcEngine.setRemoteOfferAndCreateAnswer(session.sdpOffer, isVideo, delegate)
                        }
                    }

                    if (remoteStatus.isTerminal()) {
                        notificationManager.dismissIncomingCallNotification()
                        recordHistoryFromSession(session, remoteStatus)
                        _callState.update { it.copy(status = remoteStatus) }
                        delay(1100L)
                        cleanupAfterCall(clearImmediately = true)
                    } else if (!_callState.value.isIncoming) {
                        _callState.update { current ->
                            if (current.status == CallStatus.CONNECTED && remoteStatus == CallStatus.CONNECTING) {
                                current
                            } else {
                                current.copy(status = remoteStatus)
                            }
                        }
                    }
                }
        }
    }

    private fun observeRemoteCandidates(callId: String, listenToCallerCandidates: Boolean) {
        remoteCandidatesJob?.cancel()
        remoteCandidatesJob = scope.launch {
            signalingRepository.observeRemoteCandidates(callId, listenToCallerCandidates, currentUserId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Error observing ICE candidates: ${error.message}")
                }
                .collect { candidates ->
                    candidates.forEach { rec ->
                        if (processedCandidateIds.add(rec.id)) {
                            webRtcEngine.addRemoteIceCandidate(
                                sdpMid = rec.sdpMid,
                                sdpMLineIndex = rec.sdpMLineIndex.toInt(),
                                candidateStr = rec.candidate
                            )
                        }
                    }
                }
        }
    }

    private fun buildSignalingDelegate(
        callId: String,
        isCaller: Boolean,
        participantIds: List<String>
    ): WebRtcSignalingDelegate = object : WebRtcSignalingDelegate {
        override fun onLocalOfferCreated(sdp: String) {
            scope.launch {
                signalingRepository.updateSdpOffer(callId, sdp)
            }
        }

        override fun onLocalAnswerCreated(sdp: String) {
            scope.launch {
                signalingRepository.acceptCall(callId, sdp)
            }
        }

        override fun onLocalIceCandidate(candidate: IceCandidate) {
            scope.launch {
                signalingRepository.sendIceCandidate(
                    callId = callId,
                    isCaller = isCaller,
                    participantIds = participantIds,
                    sdpMid = candidate.sdpMid ?: "0",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp
                )
            }
        }

        override fun onIceConnectionStateChanged(newState: PeerConnection.IceConnectionState) {
            scope.launch {
                when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        ringTimeoutJob?.cancel()
                        _callState.update { it.copy(status = CallStatus.CONNECTED) }
                        signalingRepository.updateCallStatus(
                            callId,
                            CallStatus.CONNECTED,
                            _callState.value.durationSeconds
                        )
                        startDurationTimer()
                        CallForegroundService.start(
                            appContext,
                            callId,
                            _callState.value.peerName,
                            "Connected",
                            _callState.value.callType == CallType.VIDEO
                        )
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        if (!_callState.value.status.isTerminal()) {
                            _callState.update { it.copy(status = CallStatus.RECONNECTING) }
                            signalingRepository.updateCallStatus(
                                callId,
                                CallStatus.RECONNECTING,
                                _callState.value.durationSeconds
                            )
                        }
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        endCallInternal(CallStatus.FAILED, "Connection interrupted. Check your internet connection.")
                    }
                    else -> Unit
                }
            }
        }

        override fun onCameraError(message: String) {
            scope.launch {
                _callState.update { it.copy(errorMessage = message) }
            }
        }
    }

    private fun startRingTimeout(callId: String) {
        ringTimeoutJob?.cancel()
        ringTimeoutJob = scope.launch {
            delay(55_000L)
            val state = _callState.value
            if (state.callId == callId && state.status == CallStatus.RINGING) {
                endCallInternal(CallStatus.MISSED, "No answer")
            }
        }
    }

    private fun startDurationTimer() {
        if (durationTimerJob?.isActive == true) return
        durationTimerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val status = _callState.value.status
                if (status == CallStatus.CONNECTED || status == CallStatus.RECONNECTING) {
                    _callState.update { it.copy(durationSeconds = it.durationSeconds + 1L) }
                }
            }
        }
    }

    private suspend fun recordHistoryFromSession(session: CallSession, terminalStatus: CallStatus) {
        if (!recordedHistoryCallIds.add(session.callId)) return
        val isCaller = session.callerId == currentUserId
        val direction = if (isCaller) CallDirection.OUTGOING else CallDirection.INCOMING
        val otherUid = if (isCaller) session.receiverId else session.callerId
        val otherName = if (isCaller) session.receiverName else session.callerName
        val otherLeafId = if (isCaller) session.receiverLeafId else session.callerLeafId
        val otherAvatar = if (isCaller) session.receiverAvatarUrl else session.callerAvatarUrl

        val outcome = when (terminalStatus) {
            CallStatus.ENDED -> if (session.acceptedAt != null || session.durationSeconds > 0L) CallOutcome.COMPLETED else CallOutcome.CANCELLED
            CallStatus.DECLINED -> CallOutcome.DECLINED
            CallStatus.MISSED -> CallOutcome.MISSED
            CallStatus.CANCELLED -> if (isCaller) CallOutcome.CANCELLED else CallOutcome.MISSED
            CallStatus.FAILED -> CallOutcome.FAILED
            else -> CallOutcome.COMPLETED
        }
        val duration = maxOf(session.durationSeconds, _callState.value.durationSeconds)
        historyRepository.recordCallHistory(
            userId = currentUserId,
            callId = session.callId,
            otherUserId = otherUid,
            otherDisplayName = otherName,
            otherLeafId = otherLeafId,
            otherAvatarUrl = otherAvatar,
            direction = direction,
            callType = CallType.fromRaw(session.callType),
            outcome = outcome,
            durationSeconds = duration
        )
    }

    fun toggleMute() {
        val next = !_callState.value.isMuted
        webRtcEngine.setMicMuted(next)
        _callState.update { it.copy(isMuted = next) }
    }

    fun toggleSpeaker() {
        val next = !_callState.value.isSpeakerOn
        webRtcEngine.setSpeakerphone(next)
        _callState.update { it.copy(isSpeakerOn = next) }
    }

    fun toggleCamera() {
        val next = !_callState.value.isCameraEnabled
        webRtcEngine.setCameraEnabled(next)
        _callState.update { it.copy(isCameraEnabled = next) }
    }

    fun switchCamera() {
        webRtcEngine.switchCamera { isFront ->
            _callState.update { it.copy(isFrontCamera = isFront) }
        }
    }

    fun attachVideoSinks(localSink: VideoSink?, remoteSink: VideoSink?) {
        webRtcEngine.attachLocalSink(localSink)
        webRtcEngine.attachRemoteSink(remoteSink)
    }

    fun clearError() {
        _callState.update { it.copy(errorMessage = null) }
    }

    private fun cleanupAfterCall(clearImmediately: Boolean) {
        activeCallDocJob?.cancel()
        remoteCandidatesJob?.cancel()
        durationTimerJob?.cancel()
        ringTimeoutJob?.cancel()
        activeCallDocJob = null
        remoteCandidatesJob = null
        durationTimerJob = null
        ringTimeoutJob = null

        webRtcEngine.releaseSession()
        notificationManager.dismissIncomingCallNotification()
        try {
            CallForegroundService.stop(appContext)
        } catch (_: Exception) {
        }
        scope.launch {
            userRepository.updateOnlineStatus(currentUserId, OnlineStatus.ONLINE)
        }
        if (clearImmediately) {
            _callState.value = ActiveCallUiState()
        }
    }

    fun dispose() {
        incomingWatcherJob?.cancel()
        statsCollectorJob?.cancel()
        networkSwitchJob?.cancel()
        cleanupAfterCall(clearImmediately = true)
        scope.cancel()
    }

    private companion object {
        const val TAG = "CallCoordinator"
    }
}
