package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.MeetingRoom
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MeetingRoom
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.FriendshipStatus
import com.example.data.MediaUrlParser
import com.example.data.Room
import com.example.data.RoomVisibility
import com.example.data.UiState
import com.example.data.UserProfile
import com.example.data.VideoSourceType
import com.example.ui.components.LiveSyncPill
import com.example.ui.components.SourceTypeBadge
import com.example.ui.components.UserAvatar
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.CoralPrimary
import com.example.ui.theme.CoralPrimaryContainer
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianCard
import com.example.ui.theme.ObsidianElevated
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.TealSync
import com.example.ui.theme.TealSyncContainer
import com.example.ui.theme.VioletRoom
import com.example.ui.viewmodel.LobbyEvent
import com.example.ui.viewmodel.LobbyViewModel
import kotlinx.coroutines.launch

private enum class LobbyTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    MY_ROOMS(R.string.tab_my_rooms, Icons.Rounded.MeetingRoom, Icons.Outlined.MeetingRoom),
    FRIENDS(R.string.tab_friends, Icons.Rounded.Group, Icons.Outlined.Group),
    PROFILE(R.string.tab_profile, Icons.Rounded.Person, Icons.Outlined.Person)
}

@Composable
fun LobbyScreen(
    viewModel: LobbyViewModel,
    userEmail: String?,
    onOpenRoom: (roomId: String) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val myRoomsState by viewModel.myRooms.collectAsStateWithLifecycle()
    val userProfileState by viewModel.userProfile.collectAsStateWithLifecycle()
    val friendshipsState by viewModel.friendships.collectAsStateWithLifecycle()
    val roomInvitesState by viewModel.roomInvites.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(LobbyTab.MY_ROOMS) }
    var showCreateSheet by remember { mutableStateOf(false) }
    var showJoinSheet by remember { mutableStateOf(false) }
    var selectedRoomIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val loadedRooms = (myRoomsState as? UiState.Success)?.data ?: emptyList()

    LaunchedEffect(loadedRooms) {
        if (selectedRoomIds.isNotEmpty()) {
            val validIds = loadedRooms.mapTo(mutableSetOf()) { it.id }
            val filtered = selectedRoomIds.intersect(validIds)
            if (filtered != selectedRoomIds) {
                selectedRoomIds = filtered
            }
        }
    }

    LaunchedEffect(currentTab) {
        if (currentTab != LobbyTab.MY_ROOMS && selectedRoomIds.isNotEmpty()) {
            selectedRoomIds = emptySet()
        }
    }

    BackHandler(enabled = currentTab == LobbyTab.MY_ROOMS && selectedRoomIds.isNotEmpty()) {
        selectedRoomIds = emptySet()
    }

    val pendingFriendsCount = remember(friendshipsState, roomInvitesState, viewModel.currentUserId) {
        val incomingReq = (friendshipsState as? UiState.Success)?.data
            ?.count { it.statusEnum == FriendshipStatus.PENDING && it.recipientId == viewModel.currentUserId }
            ?: 0
        val invites = (roomInvitesState as? UiState.Success)?.data?.size ?: 0
        incomingReq + invites
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is LobbyEvent.OpenRoom -> {
                    showCreateSheet = false
                    showJoinSheet = false
                    selectedRoomIds = emptySet()
                    onOpenRoom(event.roomId)
                }
                is LobbyEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    val profile = (userProfileState as? UiState.Success)?.data
    val displayName = profile?.displayName?.takeIf { it.isNotBlank() } ?: viewModel.currentDisplayName()
    val photoUrl = profile?.photoUrl ?: viewModel.currentPhotoUrl()

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(ObsidianBg)) {
        val isExpanded = maxWidth >= 720.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (isExpanded) {
                NavigationRail(
                    containerColor = ObsidianSurface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                ) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = stringResource(R.string.cd_brand_logo),
                        tint = TealSync,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    LobbyTab.entries.forEach { tab ->
                        val selected = currentTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (tab == LobbyTab.FRIENDS && pendingFriendsCount > 0) {
                                            Badge(containerColor = CoralPrimary) {
                                                Text(pendingFriendsCount.toString())
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                }
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = CoralPrimary,
                                selectedTextColor = CoralPrimary,
                                indicatorColor = CoralPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag("rail_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            Scaffold(
                containerColor = ObsidianBg,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                floatingActionButton = {
                    if (currentTab != LobbyTab.PROFILE && !(currentTab == LobbyTab.MY_ROOMS && selectedRoomIds.isNotEmpty())) {
                        FloatingActionButton(
                            onClick = { showCreateSheet = true },
                            containerColor = CoralPrimary,
                            contentColor = Color.White,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.testTag("fab_create_room")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.action_create_room)
                            )
                        }
                    }
                },
                bottomBar = {
                    if (!isExpanded) {
                        NavigationBar(
                            containerColor = ObsidianSurface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                        ) {
                            LobbyTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (tab == LobbyTab.FRIENDS && pendingFriendsCount > 0) {
                                                    Badge(containerColor = CoralPrimary) {
                                                        Text(pendingFriendsCount.toString())
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(tab.labelRes),
                                            maxLines = 1
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = CoralPrimary,
                                        selectedTextColor = CoralPrimary,
                                        indicatorColor = CoralPrimaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when (currentTab) {
                        LobbyTab.MY_ROOMS -> MyRoomsTab(
                            displayName = displayName,
                            photoUrl = photoUrl,
                            roomsState = myRoomsState,
                            selectedRoomIds = selectedRoomIds,
                            isBusy = isBusy,
                            onCreateClick = { showCreateSheet = true },
                            onJoinCodeClick = { showJoinSheet = true },
                            onRoomClick = { room ->
                                if (selectedRoomIds.isNotEmpty()) {
                                    selectedRoomIds = if (room.id in selectedRoomIds) {
                                        selectedRoomIds - room.id
                                    } else {
                                        selectedRoomIds + room.id
                                    }
                                } else {
                                    viewModel.openRoom(room)
                                }
                            },
                            onRoomLongClick = { room ->
                                selectedRoomIds = if (room.id in selectedRoomIds) {
                                    selectedRoomIds - room.id
                                } else {
                                    selectedRoomIds + room.id
                                }
                            },
                            onClearSelection = { selectedRoomIds = emptySet() },
                            onToggleSelectAll = {
                                val allIds = loadedRooms.mapTo(mutableSetOf()) { it.id }
                                selectedRoomIds = if (selectedRoomIds.size == allIds.size) emptySet() else allIds
                            },
                            onDeleteSelectedClick = {
                                if (selectedRoomIds.isNotEmpty()) {
                                    showDeleteConfirm = true
                                }
                            },
                            onProfileClick = { currentTab = LobbyTab.PROFILE }
                        )

                        LobbyTab.FRIENDS -> FriendsTab(
                            currentUserId = viewModel.currentUserId,
                            myFriendCode = profile?.friendCode,
                            friendshipsState = friendshipsState,
                            invitesState = roomInvitesState,
                            isBusy = isBusy,
                            onSendFriendRequest = { viewModel.sendFriendRequest(it) },
                            onAcceptRequest = { viewModel.acceptFriendRequest(it) },
                            onRemoveFriendship = { viewModel.removeFriendship(it) },
                            onAcceptInvite = { viewModel.acceptRoomInvite(it) },
                            onDismissInvite = { viewModel.dismissRoomInvite(it) },
                            onNotify = { msg ->
                                scope.launch {
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        )

                        LobbyTab.PROFILE -> ProfileTab(
                            profile = profile,
                            displayName = displayName,
                            photoUrl = photoUrl,
                            userEmail = userEmail,
                            joinedRoomsCount = (myRoomsState as? UiState.Success)?.data?.size ?: 0,
                            isBusy = isBusy,
                            onSaveName = { viewModel.updateDisplayName(it) },
                            onSignOut = onSignOut
                        )
                    }
                }
            }
        }
    }

    if (showCreateSheet) {
        CreateRoomSheet(
            isBusy = isBusy,
            onDismiss = { showCreateSheet = false },
            onCreate = { title, desc, videoUrl ->
                viewModel.createRoom(title, desc, videoUrl)
            }
        )
    }

    if (showJoinSheet) {
        JoinByCodeSheet(
            isBusy = isBusy,
            onDismiss = { showJoinSheet = false },
            onJoin = { codeOrLink -> viewModel.joinRoomByCodeOrLink(codeOrLink) }
        )
    }
    if (showDeleteConfirm && selectedRoomIds.isNotEmpty()) {
        val selectedRooms = loadedRooms.filter { it.id in selectedRoomIds }
        val allHostedByMe = selectedRooms.all { it.isHost(viewModel.currentUserId) }
        val count = selectedRooms.size
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = ObsidianCard,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(if (count == 1) "Odayı Sil" else "$count Odayı Sil")
            },
            text = {
                Text(
                    if (allHostedByMe) {
                        if (count == 1) {
                            "Seçili odayı kalıcı olarak silmek istiyor musun? Bu işlem geri alınamaz."
                        } else {
                            "Seçili $count odayı kalıcı olarak silmek istiyor musun? Bu işlem geri alınamaz."
                        }
                    } else {
                        "Seçili odalardan kurucusu oldukların kalıcı olarak silinecek, katıldığın odalardan ise ayrılacaksın. Devam etmek istiyor musun?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        showDeleteConfirm = false
                        selectedRoomIds = emptySet()
                        viewModel.deleteOrLeaveRooms(selectedRooms)
                    },
                    modifier = Modifier.testTag("confirm_delete_rooms_button")
                ) {
                    Text(
                        text = "Sil",
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Vazgeç")
                }
            }
        )
    }
}

@Composable
private fun MyRoomsTab(
    displayName: String,
    photoUrl: String?,
    roomsState: UiState<List<Room>>,
    selectedRoomIds: Set<String>,
    isBusy: Boolean,
    onCreateClick: () -> Unit,
    onJoinCodeClick: () -> Unit,
    onRoomClick: (Room) -> Unit,
    onRoomLongClick: (Room) -> Unit,
    onClearSelection: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onDeleteSelectedClick: () -> Unit,
    onProfileClick: () -> Unit
) {
    val isSelectionMode = selectedRoomIds.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = isSelectionMode,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Surface(
                color = ObsidianSurface,
                border = BorderStroke(1.dp, CoralPrimary.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag("rooms_selection_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onClearSelection,
                        modifier = Modifier.testTag("rooms_selection_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Seçimi iptal et",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "${selectedRoomIds.size} oda seçildi",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onToggleSelectAll,
                        modifier = Modifier.testTag("rooms_selection_select_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Tümünü seç",
                            tint = TealSync
                        )
                    }
                    Button(
                        onClick = onDeleteSelectedClick,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("rooms_selection_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sil", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                tint = TealSync,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "SENKRON",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = TealSync
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Merhaba, ${displayName.substringBefore(" ")}",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = onProfileClick,
                        modifier = Modifier.testTag("header_profile_button")
                    ) {
                        UserAvatar(displayName = displayName, photoUrl = photoUrl, size = 40.dp)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Quick actions pair: Create & Join by Code
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = CoralPrimary,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onCreateClick)
                            .testTag("quick_create_room_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_create_room),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        color = ObsidianCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onJoinCodeClick)
                            .testTag("quick_join_code_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = null,
                                tint = TealSync,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_join_code),
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Odalarım",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                val count = (roomsState as? UiState.Success)?.data?.size ?: 0
                if (count > 0) {
                    Text(
                        text = "$count aktif oda",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        when (roomsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = CoralPrimary)
                    }
                }
            }
            is UiState.Error -> {
                item {
                    ErrorNoticeCard(message = roomsState.message)
                }
            }
            is UiState.Success -> {
                if (roomsState.data.isEmpty()) {
                    item {
                        EmptyRoomsState(
                            title = stringResource(R.string.empty_rooms_title),
                            subtitle = stringResource(R.string.empty_rooms_subtitle),
                            onCreateClick = onCreateClick
                        )
                    }
                } else {
                    items(roomsState.data, key = { it.id }) { room ->
                        RoomCard(
                            room = room,
                            isMember = true,
                            isSelected = room.id in selectedRoomIds,
                            isSelectionMode = isSelectionMode,
                            onClick = { onRoomClick(room) },
                            onLongClick = { onRoomLongClick(room) }
                        )
                    }
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RoomCard(
    room: Room,
    isMember: Boolean,
    isSelected: Boolean,
    isSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val thumbUrl = if (room.sourceTypeEnum == VideoSourceType.YOUTUBE) {
        MediaUrlParser.youtubeThumbnailUrl(room.youtubeId)
    } else {
        room.backdropUrl?.takeIf { it.isNotBlank() }
            ?: room.posterUrl?.takeIf { it.isNotBlank() }
    }
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_player_placeholder)
    } else null
    val haptics = LocalHapticFeedback.current

    Surface(
        color = if (isSelected) CoralPrimaryContainer.copy(alpha = 0.45f) else ObsidianCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = when {
                isSelected -> CoralPrimary
                room.playing -> TealSync.copy(alpha = 0.35f)
                else -> BorderSubtle
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
            .testTag("room_card_${room.roomCode}")
    ) {
        Column {
            // Thumbnail banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp)
                    .background(ObsidianElevated)
            ) {
                Image(
                    painter = painterResource(R.drawable.img_player_placeholder),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (!thumbUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = thumbUrl,
                        contentDescription = stringResource(R.string.cd_video_thumbnail),
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0x440B0E14),
                                    Color(0x110B0E14),
                                    Color(0xCC161B26)
                                )
                            )
                        )
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp)
                        .align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiveSyncPill(isPlaying = room.playing)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = Color(0xBB0B0E14),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Group,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = room.memberCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }

                        if (isSelectionMode) {
                            Surface(
                                color = if (isSelected) CoralPrimary else Color(0xCC0B0E14),
                                shape = CircleShape,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = if (isSelected) "Seçildi" else "Seçilmedi",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (room.mediaUrl.isNotBlank()) {
                        SourceTypeBadge(room.sourceTypeEnum)
                    }
                }
            }

            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = room.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = ObsidianElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Text(
                            text = room.roomCode,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = TealSync,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (room.mediaTitle.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = room.mediaTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UserAvatar(
                            displayName = room.hostName,
                            photoUrl = room.hostPhotoUrl,
                            size = 24.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = room.hostName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }

                    Text(
                        text = if (isMember) "Odaya Gir →" else "Katıl →",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = if (isMember) TealSync else CoralPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileTab(
    profile: UserProfile?,
    displayName: String,
    photoUrl: String?,
    userEmail: String?,
    joinedRoomsCount: Int,
    isBusy: Boolean,
    onSaveName: (String) -> Unit,
    onSignOut: () -> Unit
) {
    var editingName by remember(displayName) { mutableStateOf(displayName) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Profil",
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        item {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    UserAvatar(displayName = displayName, photoUrl = photoUrl, size = 76.dp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!userEmail.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatPill(
                            label = "Aktif Oda",
                            value = joinedRoomsCount.toString(),
                            accent = CoralPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatPill(
                            label = "Toplam Katılım",
                            value = (profile?.roomsJoinedCount ?: joinedRoomsCount.toLong()).toString(),
                            accent = TealSync,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Görünen Adı Düzenle",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editingName,
                        onValueChange = { if (it.length <= 60) editingName = it },
                        singleLine = true,
                        label = { Text("Sohbette görünen adın") },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("profile_name_input")
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onSaveName(editingName) },
                        enabled = !isBusy && editingName.trim().length >= 2 && editingName.trim() != displayName,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TealSync),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("profile_save_name_button")
                    ) {
                        Text(
                            text = stringResource(R.string.action_save),
                            color = ObsidianBg,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item {
            Surface(
                color = ObsidianCard,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "Nasıl Çalışır?",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Herhangi bir video veya canlı yayın bağlantısını odaya yapıştırarak arkadaşlarınla aynı anda senkronize izleyebilirsin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onSignOut,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_sign_out),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun StatPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ObsidianElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EmptyRoomsState(
    title: String,
    subtitle: String,
    onCreateClick: () -> Unit
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_rooms)
    } else null

    Surface(
        color = ObsidianCard,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AsyncImage(
                model = R.drawable.img_empty_rooms,
                contentDescription = stringResource(R.string.cd_empty_rooms),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(0.82f)
                    .aspectRatio(4f / 3f)
                    .clip(RoundedCornerShape(16.dp))
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onCreateClick,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CoralPrimary),
                modifier = Modifier.height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_create_room),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ErrorNoticeCard(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp)
        )
    }
}
