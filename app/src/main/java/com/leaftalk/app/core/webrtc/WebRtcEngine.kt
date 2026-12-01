package com.leaftalk.app.core.webrtc

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.leaftalk.app.core.network.IceServerProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.CopyOnWriteArrayList

enum class ConnectionQuality {
    EXCELLENT, GOOD, FAIR, POOR, UNKNOWN
}

data class WebRtcStatsSnapshot(
    val quality: ConnectionQuality = ConnectionQuality.UNKNOWN,
    val rttMs: Int? = null,
    val usingTurnRelay: Boolean = false
)

interface WebRtcSignalingDelegate {
    fun onLocalOfferCreated(sdp: String)
    fun onLocalAnswerCreated(sdp: String)
    fun onLocalIceCandidate(candidate: IceCandidate)
    fun onIceConnectionStateChanged(newState: PeerConnection.IceConnectionState)
    fun onCameraError(message: String)
}

class WebRtcEngine(
    context: Context,
    private val iceServerProvider: IceServerProvider,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val eglBase: EglBase by lazy { EglBase.create() }
    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localVideoSink: VideoSink? = null
    private var remoteVideoSink: VideoSink? = null
    private val pendingRemoteCandidates = CopyOnWriteArrayList<IceCandidate>()
    private var hasRemoteDescription = false
    private var isFrontCamera = true
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var statsJob: Job? = null

    private val _stats = MutableStateFlow(WebRtcStatsSnapshot())
    val stats: StateFlow<WebRtcStatsSnapshot> = _stats.asStateFlow()

    private val _iceSummary = MutableStateFlow("")
    val iceSummary: StateFlow<String> = _iceSummary.asStateFlow()

    @Synchronized
    private fun ensureFactory() {
        if (peerConnectionFactory != null) return
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        peerConnectionFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
    }

    suspend fun startSession(
        isVideoCall: Boolean,
        delegate: WebRtcSignalingDelegate
    ): Boolean {
        return try {
            ensureFactory()
            val factory = checkNotNull(peerConnectionFactory)
            val iceConfig = iceServerProvider.buildIceServers()
            _iceSummary.value = iceConfig.summary

            configureAudioForCall(enableSpeaker = isVideoCall)
            hasRemoteDescription = false
            pendingRemoteCandidates.clear()

            val rtcConfig = PeerConnection.RTCConfiguration(iceConfig.iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                iceTransportsType = PeerConnection.IceTransportsType.ALL
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
                rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            }

            peerConnection = factory.createPeerConnection(
                rtcConfig,
                object : PeerConnection.Observer {
                    override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                        state?.let { delegate.onIceConnectionStateChanged(it) }
                    }
                    override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                    override fun onIceCandidate(candidate: IceCandidate?) {
                        candidate?.let { delegate.onLocalIceCandidate(it) }
                    }
                    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                    override fun onAddStream(stream: MediaStream?) {
                        val video = stream?.videoTracks?.firstOrNull()
                        if (video != null) {
                            attachRemoteTrack(video)
                        }
                    }
                    override fun onRemoveStream(stream: MediaStream?) {}
                    override fun onDataChannel(channel: DataChannel?) {}
                    override fun onRenegotiationNeeded() {}
                    override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                        val track = receiver?.track()
                        if (track is VideoTrack) {
                            attachRemoteTrack(track)
                        }
                    }
                    override fun onTrack(transceiver: RtpTransceiver?) {
                        val track = transceiver?.receiver?.track()
                        if (track is VideoTrack) {
                            attachRemoteTrack(track)
                        }
                    }
                }
            ) ?: return false

            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            }
            audioSource = factory.createAudioSource(audioConstraints)
            localAudioTrack = factory.createAudioTrack("ARDAMSa0", audioSource).apply {
                setEnabled(true)
            }
            peerConnection?.addTrack(localAudioTrack, listOf("ARDAMS"))

            if (isVideoCall) {
                setupLocalVideo(factory, delegate)
            }

            startStatsPolling()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start WebRTC session", e)
            delegate.onCameraError(e.localizedMessage ?: "Failed to initialize call media")
            false
        }
    }

    private fun setupLocalVideo(factory: PeerConnectionFactory, delegate: WebRtcSignalingDelegate) {
        val enumerator: CameraEnumerator = Camera2Enumerator(appContext)
        val deviceNames = enumerator.deviceNames
        val frontCamera = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
        val fallbackCamera = deviceNames.firstOrNull()
        val chosenCamera = frontCamera ?: fallbackCamera
        if (chosenCamera == null) {
            delegate.onCameraError("No camera found on this device")
            return
        }
        isFrontCamera = enumerator.isFrontFacing(chosenCamera)

        val capturer = enumerator.createCapturer(chosenCamera, object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(errorDescription: String?) {
                delegate.onCameraError(errorDescription ?: "Camera error")
            }
            override fun onCameraDisconnected() {}
            override fun onCameraFreezed(errorDescription: String?) {}
            override fun onCameraOpening(cameraName: String?) {}
            override fun onFirstFrameAvailable() {}
            override fun onCameraClosed() {}
        })
        if (capturer == null) {
            delegate.onCameraError("Unable to open device camera")
            return
        }
        videoCapturer = capturer
        surfaceTextureHelper = SurfaceTextureHelper.create("LeafTalkCapture", eglBase.eglBaseContext)
        videoSource = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(surfaceTextureHelper, appContext, videoSource!!.capturerObserver)
        try {
            capturer.startCapture(720, 1280, 30)
        } catch (e: Exception) {
            delegate.onCameraError(e.localizedMessage ?: "Failed to start camera preview")
        }

        localVideoTrack = factory.createVideoTrack("ARDAMSv0", videoSource).apply {
            setEnabled(true)
            localVideoSink?.let { addSink(it) }
        }
        peerConnection?.addTrack(localVideoTrack, listOf("ARDAMS"))
    }

    fun attachLocalSink(sink: VideoSink?) {
        localVideoSink?.let { existing ->
            localVideoTrack?.removeSink(existing)
        }
        localVideoSink = sink
        if (sink != null) {
            localVideoTrack?.addSink(sink)
        }
    }

    fun attachRemoteSink(sink: VideoSink?) {
        remoteVideoSink?.let { existing ->
            remoteVideoTrack?.removeSink(existing)
        }
        remoteVideoSink = sink
        if (sink != null) {
            remoteVideoTrack?.addSink(sink)
        }
    }

    private fun attachRemoteTrack(track: VideoTrack) {
        remoteVideoTrack = track
        track.setEnabled(true)
        remoteVideoSink?.let { track.addSink(it) }
    }

    fun createOffer(isVideoCall: Boolean, iceRestart: Boolean = false, delegate: WebRtcSignalingDelegate) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                val offer = desc ?: return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        delegate.onLocalOfferCreated(offer.description)
                    }
                }, offer)
            }
        }, constraints)
    }

    fun setRemoteOfferAndCreateAnswer(offerSdp: String, isVideoCall: Boolean, delegate: WebRtcSignalingDelegate) {
        val pc = peerConnection ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                hasRemoteDescription = true
                drainPendingCandidates()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(answerDesc: SessionDescription?) {
                        val answer = answerDesc ?: return
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                delegate.onLocalAnswerCreated(answer.description)
                            }
                        }, answer)
                    }
                }, constraints)
            }
        }, remoteDesc)
    }

    fun setRemoteAnswer(answerSdp: String) {
        val pc = peerConnection ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                hasRemoteDescription = true
                drainPendingCandidates()
            }
        }, remoteDesc)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidateStr: String) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateStr)
        if (!hasRemoteDescription) {
            pendingRemoteCandidates.add(candidate)
        } else {
            peerConnection?.addIceCandidate(candidate)
        }
    }

    private fun drainPendingCandidates() {
        val pc = peerConnection ?: return
        pendingRemoteCandidates.forEach { pc.addIceCandidate(it) }
        pendingRemoteCandidates.clear()
    }

    fun restartIce() {
        peerConnection?.restartIce()
    }

    fun setMicMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun switchCamera(onSwitched: (isFront: Boolean) -> Unit) {
        videoCapturer?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCameraNow: Boolean) {
                isFrontCamera = isFrontCameraNow
                onSwitched(isFrontCameraNow)
            }
            override fun onCameraSwitchError(errorDescription: String?) {
                Log.w(TAG, "Camera switch failed: $errorDescription")
            }
        })
    }

    fun setSpeakerphone(enabled: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (enabled) {
                    val speaker = audioManager.availableCommunicationDevices
                        .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) {
                        audioManager.setCommunicationDevice(speaker)
                    }
                } else {
                    audioManager.clearCommunicationDevice()
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = enabled
            }
        } catch (e: Exception) {
            Log.w(TAG, "Speaker toggle failed: ${e.message}")
        }
    }

    private fun configureAudioForCall(enableSpeaker: Boolean) {
        try {
            previousAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            setSpeakerphone(enableSpeaker)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to configure call audio: ${e.message}")
        }
    }

    private fun startStatsPolling() {
        statsJob?.cancel()
        statsJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(3000L)
                val pc = peerConnection ?: continue
                pc.getStats { report ->
                    var rttMs: Int? = null
                    var relay = false
                    for (stat in report.statsMap.values) {
                        if (stat.type == "candidate-pair" && stat.members["state"] == "succeeded") {
                            val rttSec = (stat.members["currentRoundTripTime"] as? Number)?.toDouble()
                            if (rttSec != null) {
                                rttMs = (rttSec * 1000.0).toInt()
                            }
                            val localCandId = stat.members["localCandidateId"] as? String
                            val localCand = localCandId?.let { report.statsMap[it] }
                            if (localCand?.members?.get("candidateType") == "relay") {
                                relay = true
                            }
                        }
                    }
                    val quality = when {
                        rttMs == null -> ConnectionQuality.GOOD
                        rttMs < 90 -> ConnectionQuality.EXCELLENT
                        rttMs < 180 -> ConnectionQuality.GOOD
                        rttMs < 320 -> ConnectionQuality.FAIR
                        else -> ConnectionQuality.POOR
                    }
                    _stats.value = WebRtcStatsSnapshot(
                        quality = quality,
                        rttMs = rttMs,
                        usingTurnRelay = relay
                    )
                }
            }
        }
    }

    fun releaseSession() {
        statsJob?.cancel()
        statsJob = null
        pendingRemoteCandidates.clear()
        hasRemoteDescription = false

        try {
            localVideoSink?.let { localVideoTrack?.removeSink(it) }
            remoteVideoSink?.let { remoteVideoTrack?.removeSink(it) }
        } catch (_: Exception) { }
        localVideoSink = null
        remoteVideoSink = null

        try {
            videoCapturer?.stopCapture()
        } catch (_: Exception) { }
        try {
            videoCapturer?.dispose()
        } catch (_: Exception) { }
        videoCapturer = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) { }
        surfaceTextureHelper = null

        try {
            localVideoTrack?.dispose()
            localAudioTrack?.dispose()
            videoSource?.dispose()
            audioSource?.dispose()
        } catch (_: Exception) { }
        localVideoTrack = null
        remoteVideoTrack = null
        localAudioTrack = null
        videoSource = null
        audioSource = null

        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Exception) { }
        peerConnection = null

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = previousAudioMode
        } catch (_: Exception) { }

        _stats.value = WebRtcStatsSnapshot()
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {
            Log.w(TAG, "SDP create failure: $error")
        }
        override fun onSetFailure(error: String?) {
            Log.w(TAG, "SDP set failure: $error")
        }
    }

    private companion object {
        const val TAG = "WebRtcEngine"
    }
}
