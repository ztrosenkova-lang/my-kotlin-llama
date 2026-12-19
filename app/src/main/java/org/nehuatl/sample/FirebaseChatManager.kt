package org.nehuatl.sample

import android.net.Uri
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.storage.FirebaseStorage

data class ChatUser(
    val uid: String,
    val name: String,
    val lastSeen: Long = 0L,
    val online: Boolean = false
)

data class ChatMessageItem(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val imageUrl: String? = null,
    val timestamp: Long = 0L
)

object FirebaseChatManager {
    private const val TAG = "FirebaseChat"
    private lateinit var database: DatabaseReference
    private lateinit var auth: FirebaseAuth
    private lateinit var storage: FirebaseStorage
    private var initialized = false

    // Слушатели, чтобы можно было отписаться
    private var publicListener: ChildEventListener? = null
    private var usersListener: ValueEventListener? = null
    private var privateListeners = mutableMapOf<String, ChildEventListener>()

    private var authReady: com.google.android.gms.tasks.Task<com.google.firebase.auth.AuthResult>? = null

    fun init() {
        if (initialized) return
        auth = FirebaseAuth.getInstance()
        database = FirebaseDatabase.getInstance("https://ii-drug-default-rtdb.europe-west1.firebasedatabase.app").reference
        storage = FirebaseStorage.getInstance()
        initialized = true
        if (auth.currentUser == null) {
            authReady = auth.signInAnonymously()
                .addOnSuccessListener { Log.d(TAG, "Anonymous auth OK: ${it.user?.uid}") }
                .addOnFailureListener { Log.e(TAG, "Auth failed: ${it.message}") }
        }
    }

    fun getMyUid(): String? = auth.currentUser?.uid

    private fun waitForAuth(onReady: () -> Unit) {
        val task = authReady
        if (task == null || task.isComplete) {
            onReady()
            return
        }
        task.addOnCompleteListener { onReady() }
    }

    // ========== ИМЯ ПОЛЬЗОВАТЕЛЯ ==========

    fun saveMyName(name: String, onDone: () -> Unit = {}) {
        waitForAuth {
            val uid = getMyUid()
            if (uid == null) {
                onDone()
                return@waitForAuth
            }
            database.child("users").child(uid).child("name").setValue(name)
                .addOnSuccessListener { onDone() }
                .addOnFailureListener { Log.e(TAG, "saveMyName failed: ${it.message}"); onDone() }
        }
    }
    fun loadMyName(onLoaded: (String?) -> Unit) {
        waitForAuth {
            val uid = getMyUid()
            if (uid == null) {
                onLoaded(null)
                return@waitForAuth
            }
            database.child("users").child(uid).child("name").get()
                .addOnSuccessListener { snapshot ->
                    onLoaded(snapshot.getValue(String::class.java))
                }
                .addOnFailureListener { onLoaded(null) }
        }
    }

    // ========== ОНЛАЙН / ОФЛАЙН ==========

    fun setOnline(online: Boolean) {
        waitForAuth { setOnlineInternal(online) }
    }

    private fun setOnlineInternal(online: Boolean) {
        val uid = getMyUid() ?: return
        val ref = database.child("users").child(uid)
        ref.child("online").setValue(online)
        ref.child("lastSeen").setValue(ServerValue.TIMESTAMP)
        if (online) {
            // При отключении Firebase сам поставит online = false
            ref.child("online").onDisconnect().setValue(false)
            ref.child("lastSeen").onDisconnect().setValue(ServerValue.TIMESTAMP)
        }
    }

    // ========== СПИСОК ПОЛЬЗОВАТЕЛЕЙ ==========

    fun listenUsers(onUsers: (List<ChatUser>) -> Unit): ValueEventListener {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = mutableListOf<ChatUser>()
                snapshot.children.forEach { child ->
                    val uid = child.key ?: return@forEach
                    val name = child.child("name").getValue(String::class.java) ?: return@forEach
                    val lastSeen = child.child("lastSeen").getValue(Long::class.java) ?: 0L
                    val online = child.child("online").getValue(Boolean::class.java) ?: false
                    list.add(ChatUser(uid, name, lastSeen, online))
                }
                onUsers(list.sortedByDescending { it.online })
            }
            override fun onCancelled(error: DatabaseError) { Log.e(TAG, "users listen: ${error.message}") }
        }
        database.child("users").addValueEventListener(listener)
        usersListener = listener
        return listener
    }

    fun removeUsersListener() {
        usersListener?.let { database.child("users").removeEventListener(it) }
        usersListener = null
    }

    // ========== ОБЩИЙ ЧАТ ==========

    fun sendPublicMessage(text: String, imageUrl: String? = null) {
        val uid = getMyUid() ?: return
        val ref = database.child("public_messages").push()
        ref.setValue(mapOf(
            "senderId" to uid,
            "senderName" to (myNameCache ?: "Аноним"),
            "text" to text,
            "imageUrl" to imageUrl,
            "timestamp" to ServerValue.TIMESTAMP
        ))
    }

    fun listenPublicMessages(
        onMessage: (ChatMessageItem) -> Unit,
        onMessageChanged: (ChatMessageItem) -> Unit = {},
        onMessageRemoved: (String) -> Unit = {}
    ): ChildEventListener {
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val item = parseMessage(snapshot) ?: return
                onMessage(item)
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                parseMessage(snapshot)?.let { onMessageChanged(it) }
            }
            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { onMessageRemoved(it) }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) { Log.e(TAG, "public listen: ${error.message}") }
        }
        database.child("public_messages").orderByChild("timestamp").limitToLast(100)
            .addChildEventListener(listener)
        publicListener = listener
        return listener
    }

    fun removePublicListener() {
        publicListener?.let { database.child("public_messages").removeEventListener(it) }
        publicListener = null
    }

    // ========== ЛИЧНЫЕ СООБЩЕНИЯ ==========

    fun sendPrivateMessage(otherUid: String, text: String, imageUrl: String? = null) {
        val myUid = getMyUid() ?: return
        val key = database.child("user_messages").push().key ?: return
        val msg = mapOf(
            "senderId" to myUid,
            "senderName" to (myNameCache ?: "Аноним"),
            "text" to text,
            "imageUrl" to imageUrl,
            "timestamp" to ServerValue.TIMESTAMP
        )
        // Пишем каждый узел отдельным setValue, а не одним updateChildren.
        // Причина: updateChildren — атомарная операция. Если хотя бы один путь
        // запрещён правилами, падает ВСЯ запись, и сообщение не уходит никуда.
        // С отдельными setValue сообщение в user_messages/$myUid/$otherUid
        // сохранится, даже если запись в чужой user_chats заблокирована.
        database.child("user_messages").child(myUid).child(otherUid).child(key).setValue(msg)
        database.child("user_messages").child(otherUid).child(myUid).child(key).setValue(msg)
        database.child("user_chats").child(myUid).child(otherUid).setValue(mapOf(
            "lastMessage" to text,
            "timestamp" to ServerValue.TIMESTAMP,
            "otherName" to (otherUserNameCache ?: "")
        ))
        database.child("user_chats").child(otherUid).child(myUid).setValue(mapOf(
            "lastMessage" to text,
            "timestamp" to ServerValue.TIMESTAMP,
            "otherName" to (myNameCache ?: "Аноним")
        ))
    }

    fun listenPrivateMessages(
        otherUid: String,
        onMessage: (ChatMessageItem) -> Unit,
        onMessageChanged: (ChatMessageItem) -> Unit = {},
        onMessageRemoved: (String) -> Unit = {}
    ): ChildEventListener {
        val myUid = getMyUid() ?: return object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val item = parseMessage(snapshot) ?: return
                onMessage(item)
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                parseMessage(snapshot)?.let { onMessageChanged(it) }
            }
            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { onMessageRemoved(it) }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) { Log.e(TAG, "private listen: ${error.message}") }
        }
        database.child("user_messages").child(myUid).child(otherUid)
            .orderByChild("timestamp").limitToLast(100)
            .addChildEventListener(listener)
        privateListeners[otherUid] = listener
        return listener
    }

    fun removePrivateListener(otherUid: String) {
        val myUid = getMyUid() ?: return
        privateListeners[otherUid]?.let {
            database.child("user_messages").child(myUid).child(otherUid).removeEventListener(it)
        }
        privateListeners.remove(otherUid)
    }

    fun removeAllListeners() {
        removePublicListener()
        removeUsersListener()
        privateListeners.keys.toList().forEach { removePrivateListener(it) }
    }

        // ========== УДАЛЕНИЕ И ОБНОВЛЕНИЕ СООБЩЕНИЙ ==========

    /**
     * Удаляет сообщение. Проверяет, что сообщение принадлежит текущему пользователю.
     * isPublic = true — общий чат, false — личный.
     */
    fun deleteMessage(messageId: String, otherUid: String, isPublic: Boolean, senderId: String) {
        val myUid = getMyUid() ?: return
        if (senderId != myUid) return  // чужое не удаляем
        if (isPublic) {
            database.child("public_messages").child(messageId).removeValue()
        } else {
            database.child("user_messages").child(myUid).child(otherUid).child(messageId).removeValue()
            database.child("user_messages").child(otherUid).child(myUid).child(messageId).removeValue()
        }
    }

    /**
     * Обновляет текст сообщения. Проверяет, что сообщение принадлежит текущему пользователю.
     * isPublic = true — общий чат, false — личный.
     */
    fun updateMessage(messageId: String, otherUid: String, newText: String, isPublic: Boolean, senderId: String) {
        val myUid = getMyUid() ?: return
        if (senderId != myUid) return  // чужое не меняем
        if (isPublic) {
            database.child("public_messages").child(messageId).child("text").setValue(newText)
        } else {
            database.child("user_messages").child(myUid).child(otherUid).child(messageId).child("text").setValue(newText)
            database.child("user_messages").child(otherUid).child(myUid).child(messageId).child("text").setValue(newText)
        }
    }
    
    // ========== КАРТИНКИ ==========

    fun uploadImage(uri: Uri, onResult: (String?) -> Unit) {
        try {
            val uid = getMyUid() ?: run { onResult(null); return }
            val ref = storage.reference.child("chat_images/$uid/${System.currentTimeMillis()}.jpg")
            ref.putFile(uri)
                .addOnSuccessListener {
                    ref.downloadUrl
                        .addOnSuccessListener { url -> onResult(url.toString()) }
                        .addOnFailureListener { onResult(null) }
                }
                .addOnFailureListener {
                    Log.e(TAG, "uploadImage failed: ${it.message}")
                    onResult(null)
                }
        } catch (e: Exception) {
            // Storage может быть не настроен (Spark plan) — не крашим приложение,
            // просто сообщение без картинки не отправится.
            Log.e(TAG, "uploadImage exception: ${e.message}")
            onResult(null)
        }
    }

    // ========== ВНУТРЕННЕЕ ==========

    var myNameCache: String? = null
        private set
    var otherUserNameCache: String? = null
        private set

    fun cacheMyName(name: String) { myNameCache = name }
    fun cacheOtherName(name: String) { otherUserNameCache = name }

    private fun parseMessage(snapshot: DataSnapshot): ChatMessageItem? {
        val id = snapshot.key ?: return null
        val senderId = snapshot.child("senderId").getValue(String::class.java) ?: return null
        val senderName = snapshot.child("senderName").getValue(String::class.java) ?: "Аноним"
        val text = snapshot.child("text").getValue(String::class.java) ?: ""
        val imageUrl = snapshot.child("imageUrl").getValue(String::class.java)
        val timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L
        return ChatMessageItem(id, senderId, senderName, text, imageUrl, timestamp)
    }

    // ========== СПИСОК ЛИЧНЫХ ЧАТОВ ==========

    data class ChatPreview(
        val otherUid: String,
        val otherName: String,
        val lastMessage: String,
        val timestamp: Long
    )

    fun listenMyChats(onChats: (List<ChatPreview>) -> Unit) {
        val myUid = getMyUid() ?: return
        database.child("user_chats").child(myUid).addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val list = mutableListOf<ChatPreview>()
                snapshot.children.forEach { child ->
                    val otherUid = child.key ?: return@forEach
                    val lastMessage = child.child("lastMessage").getValue(String::class.java) ?: return@forEach
                    val timestamp = child.child("timestamp").getValue(Long::class.java) ?: 0L
                    val otherName = child.child("otherName").getValue(String::class.java) ?: otherUid
                    list.add(ChatPreview(otherUid, otherName, lastMessage, timestamp))
                }
                onChats(list.sortedByDescending { it.timestamp })
            }
            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // ========== ИНДИКАТОР «ПЕЧАТАЕТ...» ==========

    fun setTyping(otherUid: String, typing: Boolean) {
        val myUid = getMyUid() ?: return
        val ref = database.child("user_typing").child(otherUid).child(myUid)
        if (typing) {
            ref.setValue(true)
            ref.onDisconnect().removeValue()
        } else {
            ref.removeValue()
        }
    }

    fun listenTyping(otherUid: String, onTyping: (Boolean) -> Unit): ValueEventListener {
        val myUid = getMyUid() ?: return object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                onTyping(snapshot.getValue(Boolean::class.java) ?: false)
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        database.child("user_typing").child(myUid).child(otherUid).addValueEventListener(listener)
        return listener
    }

    fun removeTypingListener(otherUid: String, listener: ValueEventListener) {
        val myUid = getMyUid() ?: return
        database.child("user_typing").child(myUid).child(otherUid).removeEventListener(listener)
    }

    // ========== СЛУШАТЕЛИ ДЛЯ ОПОВЕЩЕНИЙ ==========

    private var notifyPublicListener: ChildEventListener? = null
    private var notifyPrivateListener: ChildEventListener? = null

    fun listenAllPublicForNotify(onMessage: (ChatMessageItem) -> Unit): ChildEventListener {
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                parseMessage(snapshot)?.let(onMessage)
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) { Log.e(TAG, "notify public: ${error.message}") }
        }
        database.child("public_messages").orderByChild("timestamp").limitToLast(100)
            .addChildEventListener(listener)
        notifyPublicListener = listener
        return listener
    }

    private var notifyPrivateValueListener: ValueEventListener? = null
    private val processedPrivateKeys = mutableSetOf<String>()

    fun listenAllPrivateForNotify(onMessage: (ChatMessageItem, String) -> Unit): ValueEventListener {
        val myUid = getMyUid() ?: return object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        notifyPrivateListener?.let { database.child("user_messages").child(myUid).removeEventListener(it) }
        notifyPrivateListener = null
        notifyPrivateValueListener?.let { database.child("user_messages").child(myUid).removeEventListener(it) }
        notifyPrivateValueListener = null

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                snapshot.children.forEach { otherUidSnapshot ->
                    val otherUid = otherUidSnapshot.key ?: return@forEach
                    otherUidSnapshot.children.forEach { msgSnapshot ->
                        val key = msgSnapshot.key ?: return@forEach
                        if (processedPrivateKeys.contains(key)) return@forEach
                        processedPrivateKeys.add(key)
                        parseMessage(msgSnapshot)?.let { onMessage(it, otherUid) }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) { Log.e(TAG, "notify private: ${error.message}") }
        }
        notifyPrivateValueListener = listener
        database.child("user_messages").child(myUid).addValueEventListener(listener)
        return listener
    }

        // ========== ЧТЕНИЕ ПРОПУЩЕННЫХ СООБЩЕНИЙ ==========

    fun fetchMissedPublic(sinceTimestamp: Long, onResult: (List<ChatMessageItem>) -> Unit) {
        database.child("public_messages").orderByChild("timestamp").startAt(sinceTimestamp.toDouble())
            .get()
            .addOnSuccessListener { snapshot ->
                val list = mutableListOf<ChatMessageItem>()
                snapshot.children.forEach { child ->
                    parseMessage(child)?.let { list.add(it) }
                }
                onResult(list)
            }
            .addOnFailureListener {
                Log.e(TAG, "fetchMissedPublic failed: ${it.message}")
                onResult(emptyList())
            }
    }

    fun fetchMissedPrivate(sinceTimestamp: Long, onResult: (List<Pair<ChatMessageItem, String>>) -> Unit) {
        val myUid = getMyUid() ?: run { onResult(emptyList()); return }
        database.child("user_messages").child(myUid).get()
            .addOnSuccessListener { snapshot ->
                val list = mutableListOf<Pair<ChatMessageItem, String>>()
                snapshot.children.forEach { otherUidSnapshot ->
                    val otherUid = otherUidSnapshot.key ?: return@forEach
                    otherUidSnapshot.children.forEach { msgSnapshot ->
                        val item = parseMessage(msgSnapshot) ?: return@forEach
                        if (item.timestamp > sinceTimestamp) {
                            list.add(item to otherUid)
                        }
                    }
                }
                onResult(list.sortedBy { it.first.timestamp })
            }
            .addOnFailureListener {
                Log.e(TAG, "fetchMissedPrivate failed: ${it.message}")
                onResult(emptyList())
            }
    }

    fun removeNotifyListeners() {
        notifyPublicListener?.let { database.child("public_messages").removeEventListener(it) }
        notifyPublicListener = null
        val myUid = getMyUid()
        if (myUid != null) {
            notifyPrivateListener?.let { database.child("user_messages").child(myUid).removeEventListener(it) }
            notifyPrivateValueListener?.let { database.child("user_messages").child(myUid).removeEventListener(it) }
        }
        notifyPrivateListener = null
        notifyPrivateValueListener = null
        processedPrivateKeys.clear()
    }

    // ========== СЕРВЕРНОЕ ВРЕМЯ ==========

    fun getServerTimeOffset(callback: (Long) -> Unit) {
        database.child(".info").child("serverTimeOffset").get()
            .addOnSuccessListener { snapshot ->
                val offset = snapshot.getValue(Long::class.java) ?: 0L
                Log.d(TAG, "serverTimeOffset = $offset")
                callback(offset)
            }
            .addOnFailureListener {
                Log.e(TAG, "getServerTimeOffset failed: ${it.message}")
                callback(0L)
            }
    }

    // ========== ЛИЧНЫЕ СООБЩЕНИЯ ДЛЯ ОПОВЕЩЕНИЙ (исправленный) ==========
    // ValueEventListener обходит всё дерево user_messages/$myUid.
    // processedPrivateKeys защищает от повторного обхода уже обработанных
    // сообщений при каждом onDataChange (иначе вся история обходится заново).
    // Фильтрация по времени — в MainViewModel (по актуальному lastNotifiedPrivateTimestamp).

}
