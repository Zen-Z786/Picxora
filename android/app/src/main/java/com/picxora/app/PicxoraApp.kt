package com.picxora.app

import android.app.Application
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.picxora.app.data.local.BackendMode
import com.picxora.app.data.local.SessionManager
import com.picxora.app.data.remote.RetrofitClient
import com.picxora.app.data.repository.FirebasePicxoraRepository
import com.picxora.app.data.repository.PicxoraRepository
import com.picxora.app.data.repository.RemotePicxoraRepository
import com.picxora.app.media.CallForegroundService
import com.picxora.app.media.CallNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PicxoraApp : Application() {
    lateinit var sessionManager: SessionManager
        private set

    lateinit var retrofitClient: RetrofitClient
        private set

    private lateinit var firebaseRepo: FirebasePicxoraRepository
    private lateinit var remoteRepo: RemotePicxoraRepository
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        sessionManager = SessionManager(this)
        retrofitClient = RetrofitClient(sessionManager)
        firebaseRepo = FirebasePicxoraRepository(this, sessionManager)
        remoteRepo = RemotePicxoraRepository(this, retrofitClient)
        CallNotificationHelper.ensureChannels(this)
        startIncomingCallNotificationObserver()
    }

    private fun startIncomingCallNotificationObserver() {
        appScope.launch {
            sessionManager.currentUser.collectLatest { me ->
                if (me == null || !isFirebaseReady() || sessionManager.backendMode.value != BackendMode.FIREBASE) {
                    CallNotificationHelper.cancelIncomingCallNotification(this@PicxoraApp)
                    return@collectLatest
                }
                var hadActiveCall = false
                firebaseRepo.observeActiveCall().collectLatest { call ->
                    val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty().ifBlank { me.id }
                    if (call == null) {
                        CallNotificationHelper.cancelAllCallNotifications(this@PicxoraApp)
                        CallForegroundService.stop(this@PicxoraApp)
                        if (hadActiveCall) {
                            hadActiveCall = false
                            sendBroadcast(Intent(CallForegroundService.ACTION_CALL_ENDED_BROADCAST).setPackage(packageName))
                        }
                    } else {
                        hadActiveCall = true
                        if (call.calleeId == myUid && call.status == "ringing") {
                            CallNotificationHelper.showIncomingCallNotification(this@PicxoraApp, call)
                        } else {
                            CallNotificationHelper.cancelIncomingCallNotification(this@PicxoraApp)
                        }
                    }
                }
            }
        }
    }

    fun repository(): PicxoraRepository =
        if (sessionManager.backendMode.value == BackendMode.FIREBASE) firebaseRepo else remoteRepo

    fun isFirebaseReady(): Boolean =
        FirebaseApp.getApps(this).isNotEmpty() || sessionManager.firebaseConfig.value.isComplete()

    fun signOutAll() {
        if (FirebaseApp.getApps(this).isNotEmpty()) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        sessionManager.clearSession()
    }
}
