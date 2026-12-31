package com.example

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.attemptAutoSignIn
import com.example.auth.signOutUser
import com.example.data.MediaUrlParser
import com.example.data.SenkronRepository
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.LobbyScreen
import com.example.ui.screens.RoomScreen
import com.example.ui.player.PipController
import com.example.ui.theme.SenkronTheme
import com.example.ui.viewmodel.LobbyEvent
import com.example.ui.viewmodel.LobbyViewModel
import com.example.ui.viewmodel.RoomViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    private val pendingInviteCodeState = mutableStateOf<String?>(null)
    private var pipReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PipController.inPip.value = false
        PipController.enteringPip = false
        registerPipReceiver()
        enableEdgeToEdge()
        consumeInviteIntent(intent)
        setContent {
            SenkronTheme {
                SenkronAppContent(
                    pendingInviteCode = pendingInviteCodeState.value,
                    onConsumeInviteCode = { pendingInviteCodeState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeInviteIntent(intent)
    }

    private fun consumeInviteIntent(intent: Intent?) {
        val uriString = intent?.dataString ?: return
        val extracted = MediaUrlParser.extractRoomCode(uriString) ?: return
        pendingInviteCodeState.value = extracted
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterPipIfPossible()
    }

    override fun onResume() {
        super.onResume()
        if (!isInPictureInPictureMode) {
            PipController.inPip.value = false
            PipController.enteringPip = false
            if (isFinishing) {
                PipController.stopPlayback?.invoke()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipController.inPip.value = isInPictureInPictureMode
        Log.d(PIP_LOG_TAG, "onPictureInPictureModeChanged inPip=$isInPictureInPictureMode")
        if (!isInPictureInPictureMode) {
            PipController.enteringPip = false
        }
    }

    fun updatePipAvailability(active: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (isInPictureInPictureMode) return
        runCatching {
            setPictureInPictureParams(buildPipParams(autoEnter = active))
            Log.d(PIP_LOG_TAG, "updatePipAvailability active=$active autoEnter=$active")
        }.onFailure { err ->
            Log.d(PIP_LOG_TAG, "updatePipAvailability failed: ${err.message}")
        }
    }

    private fun enterPipIfPossible() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!PipController.hasActiveVideo || isInPictureInPictureMode) return
        PipController.enteringPip = true
        val entered = runCatching {
            enterPictureInPictureMode(buildPipParams(autoEnter = true))
        }.onFailure { err ->
            Log.d(PIP_LOG_TAG, "enterPictureInPictureMode threw: ${err.javaClass.simpleName}: ${err.message}")
        }.getOrDefault(false)
        Log.d(PIP_LOG_TAG, "enterPictureInPictureMode returned=$entered")
        if (!entered) {
            PipController.enteringPip = false
        }
    }

    private fun buildPipParams(autoEnter: Boolean = PipController.hasActiveVideo): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(listOf(pipToggleAction()))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    fun updatePipParams() {
        if (PipController.hasActiveVideo && !isInPictureInPictureMode) {
            runCatching { setPictureInPictureParams(buildPipParams()) }
        }
    }

    private fun pipToggleAction(): RemoteAction {
        val intent = Intent(ACTION_PIP_TOGGLE).setPackage(packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = PendingIntent.getBroadcast(this, PIP_REQUEST_CODE, intent, flags)
        val iconRes = if (PipController.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val icon = Icon.createWithResource(this, iconRes)
        return RemoteAction(icon, "Oynat / Duraklat", "Oynat / Duraklat", pendingIntent)
    }

    private fun registerPipReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == ACTION_PIP_TOGGLE) {
                    PipController.toggleFromPip()
                }
            }
        }
        pipReceiver = receiver
        val filter = IntentFilter(ACTION_PIP_TOGGLE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    override fun onDestroy() {
        pipReceiver?.let { runCatching { unregisterReceiver(it) } }
        pipReceiver = null
        PipController.inPip.value = false
        PipController.enteringPip = false
        super.onDestroy()
    }

    companion object {
        private const val ACTION_PIP_TOGGLE = "com.example.senkron.action.PIP_TOGGLE"
        private const val PIP_REQUEST_CODE = 4101
        private const val PIP_LOG_TAG = "SenkronPip"
    }
}

@Composable
private fun SenkronAppContent(
    pendingInviteCode: String?,
    onConsumeInviteCode: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                onUnauthenticated = { },
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        val uid = user.uid
        key(uid) {
            AuthenticatedSenkronApp(
                uid = uid,
                displayName = user.displayName ?: user.email?.substringBefore("@") ?: "İzleyici",
                email = user.email,
                photoUrl = user.photoUrl?.toString(),
                pendingInviteCode = pendingInviteCode,
                onConsumeInviteCode = onConsumeInviteCode,
                onSignOut = {
                    signOutUser(credentialManager = credentialManager, scope = scope) {
                        currentUser = null
                    }
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedSenkronApp(
    uid: String,
    displayName: String,
    email: String?,
    photoUrl: String?,
    pendingInviteCode: String?,
    onConsumeInviteCode: () -> Unit,
    onSignOut: () -> Unit
) {
    var activeRoomId by rememberSaveable(uid) { mutableStateOf<String?>(null) }

    val lobbyViewModel: LobbyViewModel = viewModel(
        key = "lobby_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val botPrefs = app.getSharedPreferences("senkron_test_bot", android.content.Context.MODE_PRIVATE)
                LobbyViewModel(
                    repository = SenkronRepository(db),
                    currentUserId = uid,
                    initialDisplayName = displayName,
                    initialPhotoUrl = photoUrl,
                    testBotPrefs = botPrefs
                )
            }
        }
    )

    LaunchedEffect(pendingInviteCode) {
        val code = pendingInviteCode ?: return@LaunchedEffect
        activeRoomId = null
        lobbyViewModel.joinRoomByCodeOrLink(code)
        onConsumeInviteCode()
    }

    LaunchedEffect(lobbyViewModel) {
        lobbyViewModel.events.collect { event ->
            if (event is LobbyEvent.OpenRoom) {
                activeRoomId = event.roomId
            }
        }
    }

    val roomId = activeRoomId
    if (roomId == null) {
        LobbyScreen(
            viewModel = lobbyViewModel,
            userEmail = email,
            onOpenRoom = { id -> activeRoomId = id },
            onSignOut = onSignOut
        )
    } else {
        key(roomId) {
            val roomViewModel: RoomViewModel = viewModel(
                key = "room_${uid}_$roomId",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                        RoomViewModel(
                            repository = SenkronRepository(db),
                            roomId = roomId,
                            currentUserId = uid,
                            userDisplayName = lobbyViewModel.currentDisplayName(),
                            userPhotoUrl = lobbyViewModel.currentPhotoUrl()
                        )
                    }
                }
            )
            RoomScreen(
                viewModel = roomViewModel,
                onBack = { activeRoomId = null }
            )
        }
    }
}
