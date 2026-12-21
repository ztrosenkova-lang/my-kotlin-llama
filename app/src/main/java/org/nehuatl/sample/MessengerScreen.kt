package org.nehuatl.sample

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
private sealed class MessengerTab {
    object Chats : MessengerTab()
    object Users : MessengerTab()
}

// ========== ФОН С ЧАСТИЦАМИ (звёзды/снежинки) ==========

private data class ParticleSeed(
    val xFraction: Float,   // 0..1 — горизонтальная позиция
    val startYFraction: Float, // 0..1 — стартовая вертикальная позиция
    val speed: Float,       // скорость падения (доля высоты в секунду)
    val phase: Float,       // фаза мерцания (0..2π)
    val sizeSp: Float       // размер символа
)

private val PARTICLE_SEEDS: List<ParticleSeed> = listOf(
    ParticleSeed(0.08f, 0.10f, 0.025f, 0.0f, 10f),
    ParticleSeed(0.17f, 0.55f, 0.018f, 1.3f, 8f),
    ParticleSeed(0.26f, 0.30f, 0.030f, 2.7f, 11f),
    ParticleSeed(0.34f, 0.75f, 0.022f, 4.1f, 9f),
    ParticleSeed(0.43f, 0.05f, 0.027f, 5.2f, 12f),
    ParticleSeed(0.52f, 0.45f, 0.020f, 0.8f, 8f),
    ParticleSeed(0.61f, 0.85f, 0.033f, 2.2f, 10f),
    ParticleSeed(0.70f, 0.20f, 0.024f, 3.9f, 9f),
    ParticleSeed(0.78f, 0.65f, 0.019f, 5.7f, 11f),
    ParticleSeed(0.86f, 0.40f, 0.028f, 1.1f, 8f),
    ParticleSeed(0.93f, 0.90f, 0.021f, 4.6f, 10f),
    ParticleSeed(0.12f, 0.80f, 0.026f, 3.3f, 9f),
    ParticleSeed(0.47f, 0.25f, 0.017f, 2.9f, 8f),
    ParticleSeed(0.67f, 0.10f, 0.031f, 0.4f, 12f),
    ParticleSeed(0.90f, 0.60f, 0.023f, 5.0f, 10f)
)

@Composable
private fun ParticleBackground(
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "particles")
    val blinkPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "blink_phase"
    )

    var fallProgress by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(150)
            fallProgress += 0.006f
            if (fallProgress >= 1f) fallProgress -= 1f
        }
    }

    val particleColor = if (isDarkTheme) {
        Color(0xFF80EFFF)
    } else {
        Color(0xFF64B5F6)
    }

    BoxWithConstraints(modifier = modifier) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val density = LocalDensity.current

        PARTICLE_SEEDS.forEach { seed ->
            val yFraction = (seed.startYFraction + fallProgress * seed.speed * 40f) % 1f
            val xPx = w * seed.xFraction
            val yPx = h * yFraction
            val alphaRaw = sin(blinkPhase + seed.phase).toFloat()
            val alpha = 0.15f + 0.55f * ((alphaRaw + 1f) * 0.5f)

            Text(
                text = "❄",
                color = particleColor.copy(alpha = alpha),
                fontSize = seed.sizeSp.sp,
                modifier = Modifier
                    .offset(
                        x = (xPx / density.density).dp,
                        y = (yPx / density.density).dp
                    )
            )
        }
    }
}

// ========== АВТОГЕНЕРИРУЕМЫЙ АВАТАР ==========

private val AVATAR_GRADIENTS = listOf(
    listOf(Color(0xFF6A11CB), Color(0xFF2575FC)),
    listOf(Color(0xFFFF512F), Color(0xFFF09819)),
    listOf(Color(0xFF11998E), Color(0xFF38EF7D)),
    listOf(Color(0xFFFC466B), Color(0xFF3F5EFB)),
    listOf(Color(0xFFF7971E), Color(0xFFFFD200)),
    listOf(Color(0xFF00C6FF), Color(0xFF0072FF)),
    listOf(Color(0xFF8E2DE2), Color(0xFF4A00E0)),
    listOf(Color(0xFFEE0979), Color(0xFFFF6A00)),
    listOf(Color(0xFF43C6AC), Color(0xFF191654)),
    listOf(Color(0xFFB24592), Color(0xFFF15F79))
)

private fun avatarGradientFor(uid: String): List<Color> {
    val hash = uid.hashCode().let { if (it < 0) -it else it }
    return AVATAR_GRADIENTS[hash % AVATAR_GRADIENTS.size]
}

private fun avatarInitialFor(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    return trimmed.take(1).uppercase()
}

@Composable
private fun UserAvatar(
    uid: String,
    name: String,
    size: Dp = 40.dp,
    online: Boolean = false,
    colors: AppColors
) {
    val gradient = avatarGradientFor(uid)
    val initial = avatarInitialFor(name)
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .background(
                    brush = Brush.linearGradient(gradient),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = initial,
                color = Color.White,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (online) {
            Box(
                modifier = Modifier
                    .size(size * 0.28f)
                    .align(Alignment.BottomEnd)
                    .background(Color(0xFF4CAF50), CircleShape)
                    .border(2.dp, colors.background, CircleShape)
            )
        }
    }
}

@Composable
fun MessengerScreen(
    viewModel: MainViewModel,
    colors: AppColors,
    isDarkTheme: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Dialog(onDismissRequest = onClose) {
        MessengerContent(
            viewModel = viewModel,
            colors = colors,
            isDarkTheme = isDarkTheme,
            onClose = onClose,
            modifier = modifier
        )
    }
}

@Composable
private fun MessengerContent(
    viewModel: MainViewModel,
    colors: AppColors,
    isDarkTheme: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var myName by remember { mutableStateOf<String?>(null) }
    var showNameDialog by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        FirebaseChatManager.init()
        FirebaseChatManager.loadMyName { name ->
            if (name.isNullOrBlank()) {
                showNameDialog = true
            } else {
                myName = name
                FirebaseChatManager.cacheMyName(name)
            }
            loading = false
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            FirebaseChatManager.removeAllListeners()
        }
    }

    if (showNameDialog) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Ваше имя", color = colors.text) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(30) },
                    placeholder = { Text("Как вас зовут?", color = colors.text.copy(alpha = 0.5f)) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.borderGray,
                        cursorColor = colors.accent
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = nameInput.trim()
                        if (name.isNotEmpty()) {
                            FirebaseChatManager.saveMyName(name) {
                                myName = name
                                FirebaseChatManager.cacheMyName(name)
                                showNameDialog = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) { Text("Сохранить", color = colors.background) }
            },
            containerColor = colors.surfaceGray
        )
    }

    var currentTab by remember { mutableStateOf<MessengerTab>(MessengerTab.Chats) }
    var openedChatUid by remember { mutableStateOf<String?>(null) }
    var openedChatName by remember { mutableStateOf<String?>(null) }

    Card(
        modifier = modifier
            .fillMaxWidth(0.95f)
            .fillMaxHeight(0.85f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.borderGray),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            colors.gradTop,
                            colors.gradMid,
                            colors.gradBottom
                        )
                    )
                )
        ) {
            ParticleBackground(
                isDarkTheme = isDarkTheme,
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            )
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
            // Шапка
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceGray.copy(alpha = 0.7f))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (openedChatUid != null) {
                    IconButton(onClick = {
                        openedChatUid = null
                        openedChatName = null
                    }) {
                        Icon(Icons.Default.ArrowBack, "Назад", tint = colors.accent)
                    }
                    UserAvatar(
                        uid = openedChatUid ?: "",
                        name = openedChatName ?: "",
                        size = 28.dp,
                        colors = colors
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = openedChatName ?: "Чат",
                        color = colors.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = "💬 Чат",
                        color = colors.accent,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, "Закрыть", tint = colors.accent)
                }
            }

            if (openedChatUid != null) {
                ChatConversation(
                    myUid = FirebaseChatManager.getMyUid(),
                    otherUid = openedChatUid!!,
                    otherName = openedChatName ?: "",
                    colors = colors,
                    isDarkTheme = isDarkTheme,
                    modifier = Modifier.weight(1f)
                )
            } else {
                // Вкладки
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceGray),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TabButton("Чаты", currentTab is MessengerTab.Chats, colors) {
                        currentTab = MessengerTab.Chats
                    }
                    TabButton("Пользователи", currentTab is MessengerTab.Users, colors) {
                        currentTab = MessengerTab.Users
                    }
                }

                when (currentTab) {
                    is MessengerTab.Chats -> ChatsList(
                        colors = colors,
                        onOpenPublic = {
                            openedChatUid = "PUBLIC"
                            openedChatName = "Общий чат"
                        },
                        onOpenPrivate = { uid, name ->
                            openedChatUid = uid
                            openedChatName = name
                        },
                        modifier = Modifier.weight(1f)
                    )
                    is MessengerTab.Users -> UsersList(
                        colors = colors,
                        onOpenPrivate = { uid, name ->
                            openedChatUid = uid
                            openedChatName = name
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun TabButton(text: String, selected: Boolean, colors: AppColors, onClick: () -> Unit) {
    Text(
        text = text,
        color = if (selected) colors.accent else colors.text.copy(alpha = 0.6f),
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
    )
}

@Composable
private fun ChatsList(
    colors: AppColors,
    onOpenPublic: () -> Unit,
    onOpenPrivate: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var chats by remember { mutableStateOf<List<FirebaseChatManager.ChatPreview>>(emptyList()) }

    LaunchedEffect(Unit) {
        FirebaseChatManager.listenMyChats { list -> chats = list }
    }

    LazyColumn(modifier = modifier.fillMaxWidth()) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenPublic() }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(colors.accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🌐", fontSize = 20.sp)
                }
                Spacer(Modifier.width(12.dp))
                Text("Общий чат", color = colors.text, fontSize = 14.sp)
            }
        }
        items(chats) { chat ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenPrivate(chat.otherUid, chat.otherName) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UserAvatar(
                    uid = chat.otherUid,
                    name = chat.otherName,
                    size = 40.dp,
                    colors = colors
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(chat.otherName, color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        chat.lastMessage,
                        color = colors.text.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun UsersList(
    colors: AppColors,
    onOpenPrivate: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var users by remember { mutableStateOf<List<ChatUser>>(emptyList()) }
    val myUid = FirebaseChatManager.getMyUid()

    LaunchedEffect(Unit) {
        FirebaseChatManager.listenUsers { list ->
            users = list.filter { it.uid != myUid }
        }
    }

    LazyColumn(modifier = modifier.fillMaxWidth()) {
        items(users) { user ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenPrivate(user.uid, user.name) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UserAvatar(
                    uid = user.uid,
                    name = user.name,
                    size = 40.dp,
                    online = user.online,
                    colors = colors
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(user.name, color = colors.text, fontSize = 14.sp)
                    Text(
                        if (user.online) "онлайн" else "офлайн",
                        color = if (user.online) colors.green else colors.text.copy(alpha = 0.5f),
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatConversation(
    myUid: String?,
    otherUid: String,
    otherName: String,
    colors: AppColors,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    var messages by remember { mutableStateOf<List<ChatMessageItem>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var pendingImageUri by remember { mutableStateOf<Uri?>(null) }
    var otherTyping by remember { mutableStateOf(false) }

    // Меню «⋮» — какое сообщение выбрано (id)
    var actionMenuMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    // Диалог редактирования
    var editingMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var editingText by remember { mutableStateOf("") }
    // Диалог удаления
    var pendingDeleteMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val typingJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val scope = rememberCoroutineScope()

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) pendingImageUri = uri
    }

    LaunchedEffect(otherUid) {
        messages = emptyList()
        // Сброс состояний диалогов при смене чата
        actionMenuMessage = null
        editingMessage = null
        pendingDeleteMessage = null

        if (otherUid == "PUBLIC") {
            FirebaseChatManager.listenPublicMessages(
                onMessage = { item -> messages = messages + item },
                onMessageChanged = { item ->
                    messages = messages.map { if (it.id == item.id) item else it }
                },
                onMessageRemoved = { id ->
                    messages = messages.filter { it.id != id }
                }
            )
        } else {
            FirebaseChatManager.listenPrivateMessages(
                otherUid = otherUid,
                onMessage = { item -> messages = messages + item },
                onMessageChanged = { item ->
                    messages = messages.map { if (it.id == item.id) item else it }
                },
                onMessageRemoved = { id ->
                    messages = messages.filter { it.id != id }
                }
            )
            val listener = FirebaseChatManager.listenTyping(otherUid) { typing ->
                otherTyping = typing
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            itemsIndexed(messages) { index, msg ->
                val currentDay = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(msg.timestamp))
                val prevDay = if (index > 0) {
                    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(messages[index - 1].timestamp))
                } else null
                if (currentDay != prevDay) {
                    val dayLabel = when (currentDay) {
                        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) -> "Сегодня"
                        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(System.currentTimeMillis() - 86400000L)) -> "Вчера"
                        else -> SimpleDateFormat("d MMMM", Locale("ru")).format(Date(msg.timestamp))
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            dayLabel,
                            color = colors.text.copy(alpha = 0.5f),
                            fontSize = 10.sp,
                            modifier = Modifier
                                .background(colors.surfaceGray, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                val isMine = msg.senderId == myUid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 260.dp)
                            .background(
                                if (isMine) colors.accent.copy(alpha = 0.25f) else colors.surfaceGray,
                                RoundedCornerShape(12.dp)
                            )
                            .padding(8.dp)
                    ) {
                        if (!isMine) {
                            Text(msg.senderName, color = colors.accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        }
                        if (msg.imageUrl != null) {
                            AsyncImage(
                                model = msg.imageUrl,
                                contentDescription = "Картинка",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Fit
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        if (msg.text.isNotBlank()) {
                            SelectionContainer {
                                Text(msg.text, color = colors.text, fontSize = 12.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(msg.timestamp))
                            Text(
                                time,
                                color = colors.text.copy(alpha = 0.4f),
                                fontSize = 8.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (isMine) {
                                Text(
                                    text = "⋮",
                                    color = colors.accent,
                                    fontSize = 16.sp,
                                    modifier = Modifier
                                        .clickable { actionMenuMessage = msg }
                                        .padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (otherTyping && otherUid != "PUBLIC") {
            Text(
                "$otherName печатает...",
                color = colors.text.copy(alpha = 0.6f),
                fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        if (pendingImageUri != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceGray)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("📷 Картинка прикреплена", color = colors.text, fontSize = 11.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { pendingImageUri = null }) {
                    Icon(Icons.Default.Close, "Убрать", tint = colors.accent)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surfaceGray)
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { imagePicker.launch("image/*") }) {
                Icon(Icons.Default.Add, "Картинка", tint = colors.accent)
            }
            OutlinedTextField(
                value = input,
                onValueChange = { newValue ->
                    input = newValue
                    if (otherUid != "PUBLIC") {
                        // Печатает — ставим true, через 2 секунды без ввода — false
                        typingJob.value?.cancel()
                        FirebaseChatManager.setTyping(otherUid, true)
                        typingJob.value = scope.launch {
                            kotlinx.coroutines.delay(2000)
                            FirebaseChatManager.setTyping(otherUid, false)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Сообщение...", color = colors.text.copy(alpha = 0.5f), fontSize = 12.sp) },
                maxLines = 3,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.text,
                    unfocusedTextColor = colors.text,
                    focusedContainerColor = colors.background,
                    unfocusedContainerColor = colors.background,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    cursorColor = colors.accent
                )
            )
            IconButton(onClick = {
                val text = input.trim()
                val uri = pendingImageUri
                if (text.isEmpty() && uri == null) return@IconButton
                input = ""
                pendingImageUri = null
                if (otherUid != "PUBLIC") FirebaseChatManager.setTyping(otherUid, false)
                if (uri != null) {
                    FirebaseChatManager.uploadImage(uri) { url ->
                        if (url != null) {
                            if (otherUid == "PUBLIC") FirebaseChatManager.sendPublicMessage(text, url)
                            else FirebaseChatManager.sendPrivateMessage(otherUid, text, url)
                        }
                    }
                } else {
                    if (otherUid == "PUBLIC") FirebaseChatManager.sendPublicMessage(text)
                    else FirebaseChatManager.sendPrivateMessage(otherUid, text)
                }
            }) {
                Icon(Icons.Default.ArrowUpward, "Отправить", tint = colors.accent)
            }
        }
    }

    // ===== МЕНЮ «⋮» ДЛЯ СВОЕГО СООБЩЕНИЯ =====
    actionMenuMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { actionMenuMessage = null },
            title = { Text("Сообщение", color = colors.text, fontSize = 14.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            editingMessage = msg
                            editingText = msg.text
                            actionMenuMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, colors.borderGray)
                    ) {
                        Text("Редактировать", color = Color.White, fontSize = 13.sp)
                    }
                    Button(
                        onClick = {
                            pendingDeleteMessage = msg
                            actionMenuMessage = null
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, colors.borderGray)
                    ) {
                        Text("Удалить", color = Color.White, fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { actionMenuMessage = null }) {
                    Text("Отмена", color = colors.text)
                }
            },
            containerColor = Color.Transparent,
            modifier = Modifier.background(
                brush = Brush.verticalGradient(
                    colors = if (isDarkTheme) {
                        listOf(Color(0xFF1A1A0F), Color(0xFF2A2A1A), Color(0xFF1A1A0F))
                    } else {
                        listOf(Color(0xFFFFF9DB), Color(0xFFFFFFFF))
                    }
                ),
                shape = RoundedCornerShape(16.dp)
            )
        )
    }

    // ===== ДИАЛОГ РЕДАКТИРОВАНИЯ =====
    editingMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("Редактировать сообщение", color = colors.text, fontSize = 14.sp) },
            text = {
                OutlinedTextField(
                    value = editingText,
                    onValueChange = { editingText = it },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text,
                        focusedContainerColor = colors.surfaceGray,
                        unfocusedContainerColor = colors.surfaceGray,
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.borderGray,
                        cursorColor = colors.accent
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (editingText.isNotBlank() && editingText != msg.text) {
                            FirebaseChatManager.updateMessage(
                                messageId = msg.id,
                                otherUid = otherUid,
                                newText = editingText,
                                isPublic = otherUid == "PUBLIC",
                                senderId = msg.senderId
                            )
                            messages = messages.map { if (it.id == msg.id) it.copy(text = editingText) else it }
                        }
                        editingMessage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                ) { Text("Сохранить", color = colors.background) }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) {
                    Text("Отмена", color = colors.accent)
                }
            },
            containerColor = colors.surfaceGray
        )
    }

    // ===== ДИАЛОГ УДАЛЕНИЯ =====
    pendingDeleteMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMessage = null },
            title = { Text("Удалить сообщение?", color = colors.text, fontSize = 14.sp) },
            text = { Text("Сообщение будет удалено у всех участников чата.", color = colors.text, fontSize = 12.sp) },
            confirmButton = {
                Button(
                    onClick = {
                        FirebaseChatManager.deleteMessage(
                            messageId = msg.id,
                            otherUid = otherUid,
                            isPublic = otherUid == "PUBLIC",
                            senderId = msg.senderId
                        )
                        messages = messages.filter { it.id != msg.id }
                        pendingDeleteMessage = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F))
                ) { Text("Удалить", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMessage = null }) {
                    Text("Отмена", color = colors.accent)
                }
            },
            containerColor = colors.surfaceGray
        )
    }
}
