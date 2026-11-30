package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.call.CameraCapabilityChecker
import com.example.call.QualitySupportInfo
import com.example.call.WebRtcCallManager
import com.example.data.model.CallSession
import com.example.data.model.CallStatus
import com.example.data.model.CallType
import com.example.data.model.VideoQualityOption
import com.example.data.repository.CallRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import org.webrtc.SurfaceViewRenderer

class CallViewModel(
    appContext: Context,
    private val currentUserId: String,
    private val myName: String,
    private val callRepo: CallRepository
) : ViewModel() {

    val webrtcManager = WebRtcCallManager(appContext)

    private val _callSession = MutableStateFlow<CallSession?>(null)
    val callSession: StateFlow<CallSession?> = _callSession.asStateFlow()

    private val _durationSeconds = MutableStateFlow(0L)
    val durationSeconds: StateFlow<Long> = _durationSeconds.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isSpeakerOn = MutableStateFlow(false)
    val isSpeakerOn: StateFlow<Boolean> = _isSpeakerOn.asStateFlow()

    private val _isCameraOn = MutableStateFlow(true)
    val isCameraOn: StateFlow<Boolean> = _isCameraOn.asStateFlow()

    private val _selectedQuality = MutableStateFlow(VideoQualityOption.HD_700P)
    val selectedQuality: StateFlow<VideoQualityOption> = _selectedQuality.asStateFlow()

    val qualityCapabilities: List<QualitySupportInfo> =
        CameraCapabilityChecker.inspectDeviceCapabilities(appContext)

    val connectionState: StateFlow<String> = webrtcManager.connectionState
    val activeResolutionText: StateFlow<String> = webrtcManager.activeResolutionText
    val qualityWarning: StateFlow<String?> = webrtcManager.qualityWarning

    private var timerJob: Job? = null
    private var observerJob: Job? = null
    private var iceObserverJob: Job? = null
    private var appliedRemoteSdp = false
    private val seenIceIds = mutableSetOf<String>()
    private var initialized = false

    fun startOutgoingCall(
        peerUid: String,
        peerName: String,
        callType: CallType,
        initialQuality: VideoQualityOption
    ) {
        if (initialized) return
        initialized = true
        _selectedQuality.value = initialQuality
        _isSpeakerOn.value = (callType == CallType.VIDEO)

        val uidA = if (currentUserId < peerUid) currentUserId else peerUid
        val uidB = if (currentUserId < peerUid) peerUid else currentUserId
        val participants = listOf(uidA, uidB)

        val pendingIce = mutableListOf<org.webrtc.IceCandidate>()
        var createdCallId: String? = null

        webrtcManager.initialize(
            isVideoCall = callType == CallType.VIDEO,
            requestedQuality = initialQuality,
            onIceCandidateGenerated = { ice ->
                val cid = createdCallId
                if (cid != null) {
                    viewModelScope.launch {
                        callRepo.sendIceCandidate(cid, participants, ice.sdpMid ?: "", ice.sdpMLineIndex, ice.sdp)
                    }
                } else {
                    pendingIce.add(ice)
                }
            }
        )

        webrtcManager.createOffer { offerSdp ->
            viewModelScope.launch {
                val res = callRepo.createOutgoingCall(
                    callerName = myName,
                    calleeId = peerUid,
                    calleeName = peerName,
                    callType = callType,
                    requestedQuality = initialQuality,
                    offerSdp = offerSdp
                )
                res.onSuccess { session ->
                    createdCallId = session.id
                    _callSession.value = session
                    for (ice in pendingIce) {
                        callRepo.sendIceCandidate(session.id, participants, ice.sdpMid ?: "", ice.sdpMLineIndex, ice.sdp)
                    }
                    pendingIce.clear()
                    observeCallSession(session.id, isCaller = true)
                }
            }
        }
    }

    fun joinIncomingCall(existingCallId: String, autoAccept: Boolean) {
        if (initialized) return
        initialized = true

        viewModelScope.launch {
            observeCallSession(existingCallId, isCaller = false, autoAccept = autoAccept)
        }
    }

    private fun observeCallSession(callId: String, isCaller: Boolean, autoAccept: Boolean = false) {
        observerJob?.cancel()
        observerJob = viewModelScope.launch {
            callRepo.observeCall(callId)
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                }
                .collect { session ->
                    session ?: return@collect
                    _callSession.value = session

                    if (!isCaller && !appliedRemoteSdp && session.offerSdp.isNotBlank() && autoAccept) {
                        appliedRemoteSdp = true
                        val callType = CallType.fromString(session.callType)
                        val reqQuality = VideoQualityOption.fromWire(session.requestedQuality)
                        _selectedQuality.value = reqQuality
                        _isSpeakerOn.value = (callType == CallType.VIDEO)

                        webrtcManager.initialize(
                            isVideoCall = callType == CallType.VIDEO,
                            requestedQuality = reqQuality,
                            onIceCandidateGenerated = { ice ->
                                viewModelScope.launch {
                                    callRepo.sendIceCandidate(
                                        session.id,
                                        session.participantUids,
                                        ice.sdpMid ?: "",
                                        ice.sdpMLineIndex,
                                        ice.sdp
                                    )
                                }
                            }
                        )
                        webrtcManager.setRemoteOfferAndCreateAnswer(session.offerSdp) { answerSdp ->
                            viewModelScope.launch {
                                callRepo.acceptCall(session.id, answerSdp)
                                startDurationTimer()
                            }
                        }
                        observeIceCandidates(session.id)
                    }

                    if (isCaller && !appliedRemoteSdp && session.answerSdp.isNotBlank()) {
                        appliedRemoteSdp = true
                        webrtcManager.setRemoteAnswer(session.answerSdp)
                        startDurationTimer()
                        observeIceCandidates(session.id)
                    }

                    if (session.status in listOf(CallStatus.ENDED.name, CallStatus.REJECTED.name, CallStatus.MISSED.name)) {
                        timerJob?.cancel()
                    }
                }
        }
    }

    private fun observeIceCandidates(callId: String) {
        iceObserverJob?.cancel()
        iceObserverJob = viewModelScope.launch {
            callRepo.observeIceCandidates(callId, currentUserId)
                .catch { error ->
                    val fe = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fe == null && error is CancellationException) throw error
                }
                .collect { list ->
                    for (cand in list) {
                        if (cand.senderId != currentUserId && seenIceIds.add(cand.id)) {
                            webrtcManager.addRemoteIceCandidate(cand.sdpMid, cand.sdpMLineIndex, cand.candidate)
                        }
                    }
                }
        }
    }

    fun selectManualVideoQuality(option: VideoQualityOption) {
        _selectedQuality.value = option
        val res = webrtcManager.applyManualVideoQuality(option)
        val cid = _callSession.value?.id ?: return
        viewModelScope.launch {
            val warn = res.exceptionOrNull()?.message.orEmpty()
            callRepo.updateCallQuality(cid, option, warn)
        }
    }

    fun toggleMic() {
        val next = !_isMuted.value
        _isMuted.value = next
        webrtcManager.setMicMuted(next)
    }

    fun toggleSpeaker() {
        val next = !_isSpeakerOn.value
        _isSpeakerOn.value = next
        webrtcManager.setSpeakerphone(next)
    }

    fun toggleCamera() {
        val next = !_isCameraOn.value
        _isCameraOn.value = next
        webrtcManager.setCameraEnabled(next)
    }

    fun switchCamera() {
        webrtcManager.switchCamera()
    }

    fun attachLocalRenderer(renderer: SurfaceViewRenderer) {
        webrtcManager.attachLocalRenderer(renderer)
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer) {
        webrtcManager.attachRemoteRenderer(renderer)
    }

    fun endCall(onEnded: () -> Unit) {
        viewModelScope.launch {
            val cid = _callSession.value?.id
            if (cid != null) {
                callRepo.terminateCall(cid, CallStatus.ENDED)
            }
            timerJob?.cancel()
            webrtcManager.release()
            onEnded()
        }
    }

    private fun startDurationTimer() {
        if (timerJob != null) return
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                _durationSeconds.value += 1L
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        observerJob?.cancel()
        iceObserverJob?.cancel()
        webrtcManager.release()
    }
}
