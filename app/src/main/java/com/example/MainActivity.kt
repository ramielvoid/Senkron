package com.example

import android.content.Intent
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
