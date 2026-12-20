package com.picxora.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ImageReader
import android.media.ToneGenerator
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Base64
import android.util.Rational
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.picxora.app.media.CallForegroundService
import com.picxora.app.media.CallNotificationHelper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

class CallActivity : ComponentActivity() {

    companion object {
        private const val LOCAL_CALL_BASE = "https://picxora.local/call"

        const val EXTRA_CALL_ID = "extra_call_id"
        const val EXTRA_IS_CALLER = "extra_is_caller"
        const val EXTRA_IS_VIDEO = "extra_is_video"
        const val EXTRA_PARTNER_NAME = "extra_partner_name"
        const val EXTRA_PARTNER_AVATAR = "extra_partner_avatar"
        const val EXTRA_ACCEPT_ON_LAUNCH = "extra_accept_on_launch"

        fun createIntent(
            context: Context,
            callId: String,
            isCaller: Boolean,
            isVideo: Boolean,
            partnerName: String,
            partnerAvatar: String,
            acceptOnLaunch: Boolean = false
        ): Intent = Intent(context, CallActivity::class.java).apply {
            putExtra(EXTRA_CALL_ID, callId)
            putExtra(EXTRA_IS_CALLER, isCaller)
            putExtra(EXTRA_IS_VIDEO, isVideo)
            putExtra(EXTRA_PARTNER_NAME, partnerName)
            putExtra(EXTRA_PARTNER_AVATAR, partnerAvatar)
            putExtra(EXTRA_ACCEPT_ON_LAUNCH, acceptOnLaunch)
        }
    }

    private var callId: String = ""
    private var isCaller: Boolean = false
    private var isVideo: Boolean = false
    private var partnerName: String = "Picxora User"
    private var partnerAvatar: String = ""

    private var webView: WebView? = null
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var callDocReg: ListenerRegistration? = null
    private var candidatesReg: ListenerRegistration? = null

    @Volatile
    private var pageReady: Boolean = false

    @Volatile
    private var callEnded: Boolean = false

    @Volatile
    private var isRequestingProjection: Boolean = false

    private var pendingOfferSdp: String? = null
    private var pendingAnswerSdp: String? = null
    private var lastAppliedOfferSdp: String? = null
    private var lastAppliedAnswerSdp: String? = null
    private val appliedCandidateIds = ConcurrentHashMap.newKeySet<String>()

    private var ringbackTone: ToneGenerator? = null
    private var ringbackRunnable: Runnable? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var lastFrameSentMs: Long = 0L

    private val endBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == CallForegroundService.ACTION_CALL_ENDED_BROADCAST) {
                endAndClose(updateRemote = false)
            }
        }
    }

    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            initializeCallExperience()
        }

    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            isRequestingProjection = false
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                CallForegroundService.setProjectionActive(this, true)
                mainHandler.postDelayed({
                    startProjectionCapture(result.resultCode, data)
                }, 220L)
            } else {
                notifyJsScreenStopped()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        readExtras(intent)
        if (callId.isBlank()) {
            finish()
            return
        }

        CallNotificationHelper.cancelIncomingCallNotification(this)
        volumeControlStream = AudioManager.STREAM_VOICE_CALL
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        ContextCompat.registerReceiver(
            this,
            endBroadcastReceiver,
            IntentFilter(CallForegroundService.ACTION_CALL_ENDED_BROADCAST),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!enterPipIfSupported()) {
                    moveTaskToBack(true)
                }
            }
        })

        val needed = buildList {
            if (ContextCompat.checkSelfPermission(this@CallActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (isVideo && ContextCompat.checkSelfPermission(this@CallActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.CAMERA)
            }
        }
        if (needed.isNotEmpty()) {
            mediaPermissionLauncher.launch(needed.toTypedArray())
        } else {
            initializeCallExperience()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_ACCEPT_ON_LAUNCH, false) && !isCaller) {
            markConnectedInFirestore()
        }
        CallNotificationHelper.cancelIncomingCallNotification(this)
    }

    private fun readExtras(intent: Intent) {
        callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        isCaller = intent.getBooleanExtra(EXTRA_IS_CALLER, false)
        isVideo = intent.getBooleanExtra(EXTRA_IS_VIDEO, false)
        partnerName = intent.getStringExtra(EXTRA_PARTNER_NAME).orEmpty().ifBlank { "Picxora User" }
        partnerAvatar = intent.getStringExtra(EXTRA_PARTNER_AVATAR).orEmpty()
    }

    private fun initializeCallExperience() {
        if (callEnded) return
        if (intent.getBooleanExtra(EXTRA_ACCEPT_ON_LAUNCH, false) && !isCaller) {
            markConnectedInFirestore()
        }

        CallForegroundService.start(
            context = this,
            callId = callId,
            partnerName = partnerName,
            partnerAvatar = partnerAvatar,
            isVideo = isVideo,
            isCaller = isCaller
        )

        requestVoiceCallAudioFocus()
        applySpeakerRouting(isVideo)

        if (isCaller) {
            startOutgoingRingback()
        }

        setupWebView()
        startFirestoreSignaling()
    }

    private fun requestVoiceCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }

    private fun releaseVoiceCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
        }
    }

    private fun applySpeakerRouting(enabled: Boolean) {
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = enabled
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val desiredType = if (enabled) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val targetDevice = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == desiredType }
                if (targetDevice != null) {
                    audioManager.setCommunicationDevice(targetDevice)
                } else if (!enabled) {
                    audioManager.clearCommunicationDevice()
                }
            }
        }
    }

    private fun markConnectedInFirestore() {
        if (callId.isBlank() || FirebaseApp.getApps(this).isEmpty()) return
        FirebaseFirestore.getInstance()
            .collection("calls")
            .document(callId)
            .update(
                mapOf(
                    "status" to "connected",
                    "answeredAtMillis" to System.currentTimeMillis()
                )
            )
    }

    private fun setupWebView() {
        val wv = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#090B12"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val uri = request?.url ?: return super.shouldInterceptRequest(view, request)
                    if (uri.scheme == "https" && uri.host == "picxora.local" && uri.path == "/call") {
                        return runCatching {
                            val stream = assets.open("call.html")
                            WebResourceResponse("text/html", "UTF-8", stream)
                        }.getOrNull()
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    mainHandler.post {
                        request.grant(request.resources)
                    }
                }
            }
            addJavascriptInterface(CallJsBridge(), "PicxoraCallBridge")
        }
        webView = wv
        setContentView(wv)

        val callUri = Uri.parse(LOCAL_CALL_BASE).buildUpon()
            .appendQueryParameter("callId", callId)
            .appendQueryParameter("isCaller", if (isCaller) "1" else "0")
            .appendQueryParameter("isVideo", if (isVideo) "1" else "0")
            .appendQueryParameter("partnerName", partnerName)
            .appendQueryParameter("partnerAvatar", partnerAvatar)
            .build()
            .toString()
        wv.loadUrl(callUri)
    }

    private fun startFirestoreSignaling() {
        if (FirebaseApp.getApps(this).isEmpty()) return
        val db = FirebaseFirestore.getInstance()
        val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val callRef = db.collection("calls").document(callId)

        callDocReg?.remove()
        callDocReg = callRef.addSnapshotListener { snap, _ ->
            if (snap == null || !snap.exists()) return@addSnapshotListener
            val status = snap.getString("status").orEmpty()
            if (status == "ended" || status == "declined") {
                endAndClose(updateRemote = false)
                return@addSnapshotListener
            }
            if (status == "connected") {
                stopOutgoingRingback()
            }

            if (!isCaller) {
                val offer = snap.get("offer") as? Map<*, *>
                val sdp = offer?.get("sdp") as? String
                if (!sdp.isNullOrBlank() && sdp != lastAppliedOfferSdp) {
                    if (pageReady) {
                        lastAppliedOfferSdp = sdp
                        dispatchOfferToJs(sdp)
                    } else {
                        pendingOfferSdp = sdp
                    }
                }
            } else {
                val answer = snap.get("answer") as? Map<*, *>
                val sdp = answer?.get("sdp") as? String
                if (!sdp.isNullOrBlank() && sdp != lastAppliedAnswerSdp) {
                    if (pageReady) {
                        lastAppliedAnswerSdp = sdp
                        dispatchAnswerToJs(sdp)
                    } else {
                        pendingAnswerSdp = sdp
                    }
                }
            }
        }

        candidatesReg?.remove()
        candidatesReg = callRef.collection("candidates").addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            for (doc in snap.documents) {
                if (!appliedCandidateIds.add(doc.id)) continue
                val senderId = doc.getString("senderId").orEmpty()
                if (myUid.isNotBlank() && senderId == myUid) continue
                val sdpMid = doc.getString("sdpMid") ?: "0"
                val sdpMLineIndex = (doc.getLong("sdpMLineIndex") ?: 0L).toInt()
                val candidate = doc.getString("candidate").orEmpty()
                if (candidate.isNotBlank()) {
                    dispatchCandidateToJs(sdpMid, sdpMLineIndex, candidate)
                }
            }
        }
    }

    private fun dispatchOfferToJs(sdp: String) {
        val quoted = JSONObject.quote(sdp)
        mainHandler.post {
            webView?.evaluateJavascript("window.onRemoteOffer($quoted)", null)
        }
    }

    private fun dispatchAnswerToJs(sdp: String) {
        val quoted = JSONObject.quote(sdp)
        mainHandler.post {
            webView?.evaluateJavascript("window.onRemoteAnswer($quoted)", null)
        }
    }

    private fun dispatchCandidateToJs(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        val qMid = JSONObject.quote(sdpMid)
        val qCand = JSONObject.quote(candidate)
        mainHandler.post {
            webView?.evaluateJavascript("window.onRemoteCandidate($qMid, $sdpMLineIndex, $qCand)", null)
        }
    }

    private fun startOutgoingRingback() {
        stopOutgoingRingback()
        ringbackTone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 58) }.getOrNull()
        val task = object : Runnable {
            override fun run() {
                if (callEnded) return
                runCatching { ringbackTone?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1000) }
                mainHandler.postDelayed(this, 3200L)
            }
        }
        ringbackRunnable = task
        mainHandler.post(task)
    }

    private fun stopOutgoingRingback() {
        ringbackRunnable?.let { mainHandler.removeCallbacks(it) }
        ringbackRunnable = null
        runCatching {
            ringbackTone?.stopTone()
            ringbackTone?.release()
        }
        ringbackTone = null
    }

    private fun requestScreenShare() {
        if (isRequestingProjection) return
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        isRequestingProjection = true
        screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
    }

    private fun startProjectionCapture(resultCode: Int, data: Intent) {
        stopProjectionCapture(notifyJs = false)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (projection == null) {
            CallForegroundService.setProjectionActive(this, false)
            notifyJsScreenStopped()
            return
        }
        mediaProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopProjectionCapture(notifyJs = true)
            }
        }, mainHandler)

        val dm = resources.displayMetrics
        val aspect = dm.heightPixels.toFloat() / dm.widthPixels.coerceAtLeast(1)
        val capWidth = 540
        val capHeight = (capWidth * aspect).toInt().coerceIn(640, 1180)
        val densityDpi = dm.densityDpi

        val thread = HandlerThread("PicxoraScreenCap").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        val reader = ImageReader.newInstance(capWidth, capHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastFrameSentMs < 75L) return@setOnImageAvailableListener
                lastFrameSentMs = now

                val plane = img.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * capWidth
                val rawBmp = Bitmap.createBitmap(
                    capWidth + rowPadding / pixelStride,
                    capHeight,
                    Bitmap.Config.ARGB_8888
                )
                rawBmp.copyPixelsFromBuffer(plane.buffer)
                val finalBmp = if (rowPadding == 0) {
                    rawBmp
                } else {
                    Bitmap.createBitmap(rawBmp, 0, 0, capWidth, capHeight).also { rawBmp.recycle() }
                }

                val baos = ByteArrayOutputStream()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 60, baos)
                finalBmp.recycle()
                val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                val quoted = JSONObject.quote(b64)
                mainHandler.post {
                    if (!callEnded) {
                        webView?.evaluateJavascript("window.onNativeScreenFrame($quoted)", null)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { img.close() }
            }
        }, handler)

        virtualDisplay = projection.createVirtualDisplay(
            "PicxoraScreenShare",
            capWidth,
            capHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    private fun stopProjectionCapture(notifyJs: Boolean) {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        runCatching { captureThread?.quitSafely() }
        captureThread = null
        captureHandler = null
        CallForegroundService.setProjectionActive(this, false)
        if (notifyJs) {
            notifyJsScreenStopped()
        }
    }

    private fun notifyJsScreenStopped() {
        mainHandler.post {
            webView?.evaluateJavascript("window.onNativeScreenStopped()", null)
        }
    }

    private fun enterPipIfSupported(): Boolean {
        if (callEnded || isRequestingProjection || isFinishing) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(9, 16))
                .build()
            return runCatching { enterPictureInPictureMode(params) }.getOrDefault(false)
        }
        return false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!callEnded && !isRequestingProjection) {
            enterPipIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        webView?.evaluateJavascript("window.setPipMode($isInPictureInPictureMode)", null)
    }

    private fun endAndClose(updateRemote: Boolean) {
        if (callEnded) return
        callEnded = true
        callDocReg?.remove()
        candidatesReg?.remove()
        stopOutgoingRingback()
        stopProjectionCapture(notifyJs = false)
        CallNotificationHelper.cancelAllCallNotifications(this)
        CallForegroundService.stop(this)

        mainHandler.post {
            runCatching {
                webView?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                    destroy()
                }
                webView = null
            }
        }

        val finishTask = Runnable {
            mainHandler.post {
                if (!isFinishing && !isDestroyed) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        finishAndRemoveTask()
                    } else {
                        finish()
                    }
                }
            }
        }

        if (updateRemote && callId.isNotBlank() && FirebaseApp.getApps(this).isNotEmpty()) {
            mainHandler.postDelayed(finishTask, 1200L)
            FirebaseFirestore.getInstance()
                .collection("calls")
                .document(callId)
                .update("status", "ended")
                .addOnCompleteListener {
                    mainHandler.removeCallbacks(finishTask)
                    finishTask.run()
                }
        } else {
            finishTask.run()
        }
    }

    override fun onDestroy() {
        callDocReg?.remove()
        candidatesReg?.remove()
        runCatching { unregisterReceiver(endBroadcastReceiver) }
        stopOutgoingRingback()
        stopProjectionCapture(notifyJs = false)
        releaseVoiceCallAudioFocus()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            }
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = AudioManager.MODE_NORMAL
        }
        runCatching { webView?.destroy() }
        webView = null
        if (!callEnded) {
            CallForegroundService.stop(this)
        }
        super.onDestroy()
    }

    private inner class CallJsBridge {
        @JavascriptInterface
        fun onPageReady() {
            pageReady = true
            pendingOfferSdp?.let { sdp ->
                pendingOfferSdp = null
                lastAppliedOfferSdp = sdp
                dispatchOfferToJs(sdp)
            }
            pendingAnswerSdp?.let { sdp ->
                pendingAnswerSdp = null
                lastAppliedAnswerSdp = sdp
                dispatchAnswerToJs(sdp)
            }
        }

        @JavascriptInterface
        fun sendOffer(sdp: String) {
            if (callId.isBlank() || FirebaseApp.getApps(this@CallActivity).isEmpty()) return
            FirebaseFirestore.getInstance()
                .collection("calls")
                .document(callId)
                .update("offer", mapOf("type" to "offer", "sdp" to sdp))
        }

        @JavascriptInterface
        fun sendAnswer(sdp: String) {
            if (callId.isBlank() || FirebaseApp.getApps(this@CallActivity).isEmpty()) return
            FirebaseFirestore.getInstance()
                .collection("calls")
                .document(callId)
                .update(
                    mapOf(
                        "answer" to mapOf("type" to "answer", "sdp" to sdp),
                        "status" to "connected",
                        "answeredAtMillis" to System.currentTimeMillis()
                    )
                )
        }

        @JavascriptInterface
        fun sendCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
            if (callId.isBlank() || FirebaseApp.getApps(this@CallActivity).isEmpty()) return
            val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
            FirebaseFirestore.getInstance()
                .collection("calls")
                .document(callId)
                .collection("candidates")
                .add(
                    mapOf(
                        "senderId" to myUid,
                        "sdpMid" to sdpMid,
                        "sdpMLineIndex" to sdpMLineIndex,
                        "candidate" to candidate
                    )
                )
        }

        @JavascriptInterface
        fun setSpeaker(enabled: Boolean) {
            mainHandler.post {
                applySpeakerRouting(enabled)
            }
        }

        @JavascriptInterface
        fun toggleScreenShare(enable: Boolean) {
            mainHandler.post {
                if (enable) {
                    requestScreenShare()
                } else {
                    stopProjectionCapture(notifyJs = true)
                }
            }
        }

        @JavascriptInterface
        fun onCallStatus(status: String) {
            if (status == "connected") {
                mainHandler.post { stopOutgoingRingback() }
            }
        }

        @JavascriptInterface
        fun endCall() {
            endAndClose(updateRemote = true)
        }
    }
}
