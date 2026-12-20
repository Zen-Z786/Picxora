package com.picxora.app.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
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
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.AudioDeviceModule
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.TimeUnit

/**
 * Manages a peer-to-peer WebRTC voice/video call session with dynamic Cloudflare TURN relays
 * and hardware + WebRTC Noise Suppression / Echo Cancellation over Firestore `calls/{callId}`.
 */
class WebRtcCallManager(
    context: Context,
    private val callId: String,
    private val myUid: String,
    private val isCaller: Boolean,
    private val isVideoCall: Boolean,
    private val onRemoteEnded: () -> Unit
) {
    private val appContext = context.applicationContext
    private val eglBase: EglBase = EglBase.create()
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private val _iceState = MutableStateFlow("CONNECTING")
    val iceState: StateFlow<String> = _iceState.asStateFlow()

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var audioDeviceModule: AudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var callDocListener: ListenerRegistration? = null
    private var candidatesListener: ListenerRegistration? = null
    private val processedCandidateIds = HashSet<String>()
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()

    @Volatile
    private var disposed = false
    @Volatile
    private var offerHandled = false
    @Volatile
    private var answerHandled = false
    @Volatile
    private var remoteDescSet = false

    private val lock = Any()

    private fun firestoreDb(): FirebaseFirestore? = runCatching {
        if (FirebaseApp.getApps(appContext).isNotEmpty()) FirebaseFirestore.getInstance() else null
    }.getOrNull()

    fun start() {
        if (disposed) return
        scope.launch {
            val iceServers = fetchIceServers()
            if (disposed) return@launch
            startPeerConnection(iceServers)
        }
    }

    private fun fetchIceServers(): List<PeerConnection.IceServer> {
        val result = mutableListOf<PeerConnection.IceServer>()
        runCatching {
            val client = OkHttpClient.Builder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(TURN_CREDENTIALS_URL)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val raw = resp.body?.string().orEmpty()
                    if (raw.isNotBlank()) {
                        val json = JSONObject(raw)
                        val arr = json.optJSONArray("iceServers")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val item = arr.optJSONObject(i) ?: continue
                                val urlsList = mutableListOf<String>()
                                val urlsArr = item.optJSONArray("urls")
                                if (urlsArr != null) {
                                    for (u in 0 until urlsArr.length()) {
                                        val s = urlsArr.optString(u)
                                        if (s.isNotBlank()) urlsList.add(s)
                                    }
                                } else {
                                    val single = item.optString("urls").ifBlank { item.optString("url") }
                                    if (single.isNotBlank()) urlsList.add(single)
                                }
                                if (urlsList.isEmpty()) continue
                                val builder = PeerConnection.IceServer.builder(urlsList)
                                val uname = item.optString("username")
                                val cred = item.optString("credential")
                                if (uname.isNotBlank() && cred.isNotBlank()) {
                                    builder.setUsername(uname).setPassword(cred)
                                }
                                result.add(builder.createIceServer())
                            }
                        }
                    }
                }
            }
        }
        // Always include reliable public STUN endpoints as well
        result.add(PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer())
        result.add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
        result.add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer())
        return result
    }

    private fun startPeerConnection(iceServers: List<PeerConnection.IceServer>) {
        if (disposed) return
        ensureFactoryInitialized(appContext)

        val adm = JavaAudioDeviceModule.builder(appContext)
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()
        audioDeviceModule = adm

        val factory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
        peerConnectionFactory = factory

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceCandidatePoolSize = 4
        }

        val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (disposed || state == null) return
                _iceState.value = state.name
                if (state == PeerConnection.IceConnectionState.FAILED) {
                    runCatching { peerConnection?.restartIce() }
                }
            }
            override fun onStandardizedIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (disposed || newState == null) return
                _iceState.value = newState.name
            }
            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (disposed || newState == null) return
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> _iceState.value = "CONNECTED"
                    PeerConnection.PeerConnectionState.FAILED -> {
                        _iceState.value = "FAILED"
                        runCatching { peerConnection?.restartIce() }
                    }
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (disposed || candidate == null) return
                sendIceCandidate(candidate)
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) {
                if (disposed || stream == null) return
                stream.audioTracks?.firstOrNull()?.let { a ->
                    runCatching {
                        a.setEnabled(true)
                        a.setVolume(1.0)
                    }
                }
                stream.videoTracks?.firstOrNull()?.let { v ->
                    runCatching { v.setEnabled(true) }
                    _remoteVideoTrack.value = v
                }
            }
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(dc: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                if (disposed) return
                when (val track = receiver?.track()) {
                    is AudioTrack -> runCatching {
                        track.setEnabled(true)
                        track.setVolume(1.0)
                    }
                    is VideoTrack -> {
                        runCatching { track.setEnabled(true) }
                        _remoteVideoTrack.value = track
                    }
                }
            }
            override fun onTrack(transceiver: RtpTransceiver?) {
                if (disposed) return
                when (val track = transceiver?.receiver?.track()) {
                    is AudioTrack -> runCatching {
                        track.setEnabled(true)
                        track.setVolume(1.0)
                    }
                    is VideoTrack -> {
                        runCatching { track.setEnabled(true) }
                        _remoteVideoTrack.value = track
                    }
                }
            }
        })
        peerConnection = pc ?: return

        val streamIds = listOf("PICXORA_STREAM")
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression2", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googTypingNoiseDetection", "true"))
        }
        val aSource = factory.createAudioSource(audioConstraints)
        audioSource = aSource
        val aTrack = factory.createAudioTrack("PICXORA_AUD_0", aSource)
        aTrack.setEnabled(true)
        localAudioTrack = aTrack
        pc.addTrack(aTrack, streamIds)

        if (isVideoCall &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            setupLocalVideo(factory, pc, streamIds)
        }

        attachFirestoreSignaling()
        if (isCaller) {
            createAndPublishOffer()
        }
    }

    private fun setupLocalVideo(
        factory: PeerConnectionFactory,
        pc: PeerConnection,
        streamIds: List<String>
    ) {
        runCatching {
            val enumerator = Camera2Enumerator(appContext)
            val deviceNames = enumerator.deviceNames
            val frontName = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            val chosenName = frontName ?: deviceNames.firstOrNull() ?: return
            val capturer = enumerator.createCapturer(chosenName, null) ?: return
            videoCapturer = capturer

            val helper = SurfaceTextureHelper.create("PicxoraCaptureThread", eglBase.eglBaseContext)
            surfaceTextureHelper = helper
            val vSource = factory.createVideoSource(capturer.isScreencast)
            videoSource = vSource
            capturer.initialize(helper, appContext, vSource.capturerObserver)
            runCatching { capturer.startCapture(720, 1280, 30) }
                .onFailure { runCatching { capturer.startCapture(640, 480, 24) } }

            val vTrack = factory.createVideoTrack("PICXORA_VID_0", vSource)
            vTrack.setEnabled(true)
            _localVideoTrack.value = vTrack
            pc.addTrack(vTrack, streamIds)
        }
    }

    private fun attachFirestoreSignaling() {
        val db = firestoreDb() ?: return
        val callRef = db.collection("calls").document(callId)

        callDocListener = callRef.addSnapshotListener { snap, _ ->
            if (disposed || snap == null || !snap.exists()) return@addSnapshotListener
            val status = snap.getString("status").orEmpty()
            if (status == "ended" || status == "declined" || status == "missed") {
                onRemoteEnded()
                return@addSnapshotListener
            }

            if (isCaller && !answerHandled) {
                val answerMap = snap.get("answer") as? Map<*, *>
                val sdp = answerMap?.get("sdp")?.toString().orEmpty()
                if (sdp.isNotBlank()) {
                    answerHandled = true
                    applyRemoteDescription(SessionDescription(SessionDescription.Type.ANSWER, sdp))
                }
            } else if (!isCaller && !offerHandled) {
                val offerMap = snap.get("offer") as? Map<*, *>
                val sdp = offerMap?.get("sdp")?.toString().orEmpty()
                if (sdp.isNotBlank()) {
                    offerHandled = true
                    applyRemoteDescription(SessionDescription(SessionDescription.Type.OFFER, sdp)) {
                        createAndPublishAnswer()
                    }
                }
            }
        }

        candidatesListener = callRef.collection("candidates").addSnapshotListener { snap, _ ->
            if (disposed || snap == null) return@addSnapshotListener
            for (doc in snap.documents) {
                val addedNow = synchronized(lock) { processedCandidateIds.add(doc.id) }
                if (!addedNow) continue
                val senderId = doc.getString("senderId").orEmpty()
                if (senderId == myUid) continue
                val sdpMid = doc.getString("sdpMid") ?: continue
                val mLine = (doc.getLong("sdpMLineIndex") ?: continue).toInt()
                val candStr = doc.getString("candidate") ?: continue
                val candidate = IceCandidate(sdpMid, mLine, candStr)
                synchronized(lock) {
                    if (remoteDescSet) {
                        peerConnection?.addIceCandidate(candidate)
                    } else {
                        pendingRemoteCandidates.add(candidate)
                    }
                }
            }
        }
    }

    private fun sdpMediaConstraints(): MediaConstraints = MediaConstraints().apply {
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
    }

    private fun createAndPublishOffer() {
        val pc = peerConnection ?: return
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (disposed || desc == null) return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        firestoreDb()?.collection("calls")?.document(callId)?.update(
                            "offer",
                            mapOf("type" to desc.type.canonicalForm(), "sdp" to desc.description)
                        )
                    }
                }, desc)
            }
        }, sdpMediaConstraints())
    }

    private fun createAndPublishAnswer() {
        val pc = peerConnection ?: return
        pc.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (disposed || desc == null) return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        firestoreDb()?.collection("calls")?.document(callId)?.update(
                            mapOf(
                                "answer" to mapOf("type" to desc.type.canonicalForm(), "sdp" to desc.description),
                                "status" to "connected",
                                "answeredAtMillis" to System.currentTimeMillis()
                            )
                        )
                    }
                }, desc)
            }
        }, sdpMediaConstraints())
    }

    private fun applyRemoteDescription(desc: SessionDescription, afterSet: (() -> Unit)? = null) {
        val pc = peerConnection ?: return
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                if (disposed) return
                synchronized(lock) {
                    remoteDescSet = true
                    for (cand in pendingRemoteCandidates) {
                        pc.addIceCandidate(cand)
                    }
                    pendingRemoteCandidates.clear()
                }
                afterSet?.invoke()
            }
        }, desc)
    }

    private fun sendIceCandidate(candidate: IceCandidate) {
        firestoreDb()?.collection("calls")?.document(callId)
            ?.collection("candidates")
            ?.add(
                mapOf(
                    "senderId" to myUid,
                    "sdpMid" to candidate.sdpMid,
                    "sdpMLineIndex" to candidate.sdpMLineIndex,
                    "candidate" to candidate.sdp
                )
            )
    }

    fun setMicMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraEnabled(enabled: Boolean) {
        _localVideoTrack.value?.setEnabled(enabled)
    }

    fun flipCamera() {
        runCatching {
            (videoCapturer as? CameraVideoCapturer)?.switchCamera(null)
        }
    }

    fun release() {
        if (disposed) return
        disposed = true
        scope.cancel()
        runCatching { callDocListener?.remove() }
        runCatching { candidatesListener?.remove() }
        callDocListener = null
        candidatesListener = null
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        runCatching { _localVideoTrack.value?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { localAudioTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { peerConnectionFactory?.dispose() }
        runCatching { audioDeviceModule?.release() }
        runCatching { eglBase.release() }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(err: String?) = Unit
        override fun onSetFailure(err: String?) = Unit
    }

    companion object {
        private const val TURN_CREDENTIALS_URL = "https://picxora-admin-panel.dangerking0d.workers.dev/turn-credentials"

        @Volatile
        private var factoryInitialized = false

        private fun ensureFactoryInitialized(appContext: Context) {
            if (factoryInitialized) return
            synchronized(this) {
                if (!factoryInitialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(appContext)
                            .setEnableInternalTracer(false)
                            .createInitializationOptions()
                    )
                    factoryInitialized = true
                }
            }
        }
    }
}
