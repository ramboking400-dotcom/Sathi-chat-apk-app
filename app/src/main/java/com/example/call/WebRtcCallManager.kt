package com.example.call

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.example.data.model.VideoQualityOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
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
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

class WebRtcCallManager(private val context: Context) {

    val eglBase: EglBase = EglBase.create()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var remoteVideoTrack: VideoTrack? = null

    private val _connectionState = MutableStateFlow("Initializing...")
    val connectionState: StateFlow<String> = _connectionState.asStateFlow()

    private val _activeResolutionText = MutableStateFlow("700p")
    val activeResolutionText: StateFlow<String> = _activeResolutionText.asStateFlow()

    private val _qualityWarning = MutableStateFlow<String?>(null)
    val qualityWarning: StateFlow<String?> = _qualityWarning.asStateFlow()

    private var currentQuality: VideoQualityOption = VideoQualityOption.HD_700P
    private var isVideoEnabledCall: Boolean = false
    private var isMicMuted: Boolean = false
    private var isSpeakerOn: Boolean = false
    private var isCameraEnabled: Boolean = true

    fun initialize(
        isVideoCall: Boolean,
        requestedQuality: VideoQualityOption,
        onIceCandidateGenerated: (IceCandidate) -> Unit
    ) {
        isVideoEnabledCall = isVideoCall
        currentQuality = requestedQuality
        _activeResolutionText.value = if (isVideoCall) requestedQuality.label else "Audio HD"

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory?.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                    _connectionState.value = when (state) {
                        PeerConnection.IceConnectionState.CHECKING -> "Connecting..."
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> "Connected (Encrypted)"
                        PeerConnection.IceConnectionState.DISCONNECTED -> "Reconnecting..."
                        PeerConnection.IceConnectionState.FAILED -> "Connection Interrupted"
                        PeerConnection.IceConnectionState.CLOSED -> "Call Ended"
                        else -> "Connecting..."
                    }
                }

                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(candidate: IceCandidate?) {
                    candidate?.let(onIceCandidateGenerated)
                }

                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack) {
                        remoteVideoTrack = track
                        remoteRenderer?.let { track.addSink(it) }
                    }
                }
            }
        )

        setupLocalAudio()
        if (isVideoCall) {
            setupLocalVideo(requestedQuality)
        }
        setSpeakerphone(isVideoCall)
    }

    private fun setupLocalAudio() {
        val f = factory ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        }
        audioSource = f.createAudioSource(constraints)
        localAudioTrack = f.createAudioTrack("sathi_audio_0", audioSource).apply {
            setEnabled(!isMicMuted)
        }
        peerConnection?.addTrack(localAudioTrack, listOf("sathi_stream"))
    }

    private fun setupLocalVideo(quality: VideoQualityOption) {
        val f = factory ?: return
        val enumerator = Camera2Enumerator(context)
        val deviceNames = enumerator.deviceNames
        val frontCam = deviceNames.firstOrNull { enumerator.isFrontFacing(it) } ?: deviceNames.firstOrNull()
        if (frontCam == null) {
            _qualityWarning.value = "No camera found on this device. Switch to audio or enable a camera."
            return
        }

        val capturer = enumerator.createCapturer(frontCam, object : CameraVideoCapturer.CameraEventsHandler {
            override fun onCameraError(errorDescription: String?) {
                _qualityWarning.value = "Camera cannot sustain ${currentQuality.label}: $errorDescription. Please select a lower resolution manually."
            }

            override fun onCameraDisconnected() {}
            override fun onCameraFreezed(errorDescription: String?) {
                _qualityWarning.value = "Video stream stalled at ${currentQuality.label}. Select another resolution manually."
            }

            override fun onCameraOpening(cameraName: String?) {}
            override fun onFirstFrameAvailable() {}
            override fun onCameraClosed() {}
        }) ?: return

        videoCapturer = capturer
        surfaceTextureHelper = SurfaceTextureHelper.create("SathiCaptureThread", eglBase.eglBaseContext)
        videoSource = f.createVideoSource(capturer.isScreencast)
        capturer.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)

        val caps = CameraCapabilityChecker.inspectDeviceCapabilities(context)
        val support = caps.firstOrNull { it.option == quality }
        if (support != null && !support.isSupported) {
            _qualityWarning.value = "${support.reason} Please select a supported resolution manually."
        } else {
            runCatching {
                capturer.startCapture(quality.width, quality.height, quality.fps)
            }.onFailure {
                _qualityWarning.value = "Unable to start ${quality.label} (${quality.width}x${quality.height}). Select another resolution manually."
            }
        }

        localVideoTrack = f.createVideoTrack("sathi_video_0", videoSource).apply {
            setEnabled(isCameraEnabled)
        }
        localRenderer?.let { localVideoTrack?.addSink(it) }
        peerConnection?.addTrack(localVideoTrack, listOf("sathi_stream"))
        enforceMaintainResolutionPreference()
    }

    /**
     * Prevents WebRTC from silently downgrading resolution below the user's manual selection.
     */
    private fun enforceMaintainResolutionPreference() {
        val senders = peerConnection?.senders ?: return
        for (sender in senders) {
            if (sender.track()?.kind() == "video") {
                val params = sender.parameters
                params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
                runCatching { sender.parameters = params }
            }
        }
    }

    fun applyManualVideoQuality(option: VideoQualityOption): Result<String> {
        currentQuality = option
        val caps = CameraCapabilityChecker.inspectDeviceCapabilities(context)
        val support = caps.firstOrNull { it.option == option }
        if (support != null && !support.isSupported) {
            _qualityWarning.value = support.reason
            return Result.failure(IllegalStateException(support.reason))
        }

        val capturer = videoCapturer
        if (capturer == null) {
            val msg = "Camera capturer inactive; cannot switch to ${option.label}."
            _qualityWarning.value = msg
            return Result.failure(IllegalStateException(msg))
        }

        return runCatching {
            capturer.changeCaptureFormat(option.width, option.height, option.fps)
            enforceMaintainResolutionPreference()
            _activeResolutionText.value = option.label
            _qualityWarning.value = null
            option.label
        }.onFailure { err ->
            val msg = "Device/camera could not apply ${option.label}: ${err.message}. Select another resolution."
            _qualityWarning.value = msg
        }
    }

    fun clearWarning() {
        _qualityWarning.value = null
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        localRenderer = renderer
        runCatching {
            renderer.init(eglBase.eglBaseContext, null)
            renderer.setMirror(true)
            renderer.setZOrderMediaOverlay(true)
            localVideoTrack?.addSink(renderer)
        }
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        remoteRenderer = renderer
        runCatching {
            renderer.init(eglBase.eglBaseContext, null)
            remoteVideoTrack?.addSink(renderer)
        }
    }

    fun switchCamera() {
        videoCapturer?.switchCamera(null)
    }

    fun setMicMuted(muted: Boolean) {
        isMicMuted = muted
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraEnabled(enabled: Boolean) {
        isCameraEnabled = enabled
        localVideoTrack?.setEnabled(enabled)
    }

    fun setSpeakerphone(on: Boolean) {
        isSpeakerOn = on
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (on) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                val target = audioManager.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = on
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = on
            }
        }
    }

    fun createOffer(onOfferCreated: (String) -> Unit) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoEnabledCall) "true" else "false"))
        }
        peerConnection?.createOffer(object : SimpleSdpObserver("CreateOffer") {
            override fun onCreateSuccess(desc: SessionDescription?) {
                desc ?: return
                peerConnection?.setLocalDescription(SimpleSdpObserver("SetLocalOffer"), desc)
                onOfferCreated(desc.description)
            }
        }, constraints)
    }

    fun setRemoteOfferAndCreateAnswer(offerSdp: String, onAnswerCreated: (String) -> Unit) {
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        peerConnection?.setRemoteDescription(object : SimpleSdpObserver("SetRemoteOffer") {
            override fun onSetSuccess() {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoEnabledCall) "true" else "false"))
                }
                peerConnection?.createAnswer(object : SimpleSdpObserver("CreateAnswer") {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        desc ?: return
                        peerConnection?.setLocalDescription(SimpleSdpObserver("SetLocalAnswer"), desc)
                        onAnswerCreated(desc.description)
                    }
                }, constraints)
            }
        }, remoteDesc)
    }

    fun setRemoteAnswer(answerSdp: String) {
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        peerConnection?.setRemoteDescription(SimpleSdpObserver("SetRemoteAnswer"), remoteDesc)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun release() {
        runCatching {
            videoCapturer?.stopCapture()
            videoCapturer?.dispose()
        }
        videoCapturer = null
        runCatching { localRenderer?.release() }
        runCatching { remoteRenderer?.release() }
        localRenderer = null
        remoteRenderer = null
        runCatching { localAudioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { localVideoTrack?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            }
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        runCatching { eglBase.release() }
    }

    private open class SimpleSdpObserver(private val tag: String) : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {
            Log.w("WebRtcCallManager", "$tag create failure: $error")
        }

        override fun onSetFailure(error: String?) {
            Log.w("WebRtcCallManager", "$tag set failure: $error")
        }
    }
}
