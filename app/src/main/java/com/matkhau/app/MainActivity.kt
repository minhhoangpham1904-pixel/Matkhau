package com.matkhau.app

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var vault: Vault
    private lateinit var appLock: AppLock
    private val list = mutableStateListOf<Entry>()
    private var unlocked by mutableStateOf(false)
    private var lockMessage by mutableStateOf("")
    private var pendingImportUri by mutableStateOf<Uri?>(null)
    private var fpEnabled by mutableStateOf(true)
    private var hasPw by mutableStateOf(false)
    private var lockTimeout by mutableStateOf(300_000L)

    private val authenticators = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    private var authenticating = false
    private var skipLock = false
    private var leftAt = 0L
    private var exportPassword: CharArray? = null
    private val handler = Handler(Looper.getMainLooper())

    private val createDoc = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        skipLock = false
        val pw = exportPassword
        exportPassword = null
        if (uri != null && pw != null) {
            try {
                val data = vault.exportBackup(pw)
                contentResolver.openOutputStream(uri)?.use { it.write(data) }
                toast("Đã lưu file sao lưu")
            } catch (e: Exception) {
                toast("Lỗi khi sao lưu")
            }
        }
        pw?.fill('0')
    }

    private val openDoc = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        skipLock = false
        pendingImportUri = uri
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        vault = Vault(applicationContext)
        appLock = AppLock(applicationContext)
        fpEnabled = appLock.fingerprintEnabled()
        hasPw = appLock.hasPassword()
        lockTimeout = appLock.lockTimeoutMs()
        setContent {
            MaterialTheme(colorScheme = BlackColors) {
                Surface(Modifier.fillMaxSize()) {
                    if (unlocked) VaultScreen() else LockScreen()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (unlocked && !skipLock && lockTimeout >= 0 &&
            SystemClock.elapsedRealtime() - leftAt >= lockTimeout
        ) {
            lockNow()
        }
        if (!unlocked && fpEnabled) authenticate()
    }

    override fun onStop() {
        super.onStop()
        leftAt = SystemClock.elapsedRealtime()
    }

    private fun toast(s: String) =
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun refresh() {
        list.clear()
        list.addAll(vault.entries)
    }

    private fun lockNow() {
        unlocked = false
        vault.entries.clear()
        list.clear()
    }

    private fun unlockVault() {
        try {
            vault.load()
            refresh()
            lockMessage = ""
            unlocked = true
        } catch (e: Exception) {
            lockMessage = "Không đọc được dữ liệu đã lưu."
        }
    }

    private fun canUseFingerprint(): Boolean =
        BiometricManager.from(this).canAuthenticate(authenticators) ==
            BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticate() {
        if (authenticating || !fpEnabled) return
        if (!canUseFingerprint()) {
            if (!hasPw) {
                lockMessage =
                    "Máy chưa cài khóa màn hình hoặc vân tay. Hãy cài trong Cài đặt rồi mở lại app."
            }
            return
        }
        lockMessage = ""
        authenticating = true
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticating = false
                    unlockVault()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authenticating = false
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Mở khóa Mật Khẩu")
            .setSubtitle("Dùng vân tay hoặc khóa màn hình")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun submitPassword(text: String) {
        val chars = text.toCharArray()
        if (appLock.check(chars)) {
            unlockVault()
        } else {
            lockMessage = "Sai mật khẩu"
        }
        chars.fill('0')
    }

    private fun copy(text: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("mk", text)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            try {
                cm.setPrimaryClip(ClipData.newPlainText("", ""))
            } catch (e: Exception) {
            }
        }, 30_000)
    }

    private fun doImport(uri: Uri, pw: CharArray) {
        try {
            val data = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val n = vault.importBackup(data, pw)
            refresh()
            toast("Đã nhập $n mục")
        } catch (e: Exception) {
            toast("Sai mật khẩu chủ hoặc file không hợp lệ")
        }
        pw.fill('0')
    }

    private fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            toast("Có lỗi khi lưu dữ liệu")
        }
    }

    @Composable
    private fun LockScreen() {
        var pw by remember { mutableStateOf("") }
        val canFp = fpEnabled && canUseFingerprint()

        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Lock, null, Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text("Mật Khẩu đang khóa", style = MaterialTheme.typography.titleLarge)
            if (lockMessage.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(lockMessage)
            }
            Spacer(Modifier.height(24.dp))
            if (hasPw) {
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text("Mật khẩu đăng nhập") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    enabled = pw.isNotEmpty(),
                    onClick = {
                        submitPassword(pw)
                        pw = ""
                    }
                ) { Text("Mở khóa bằng mật khẩu") }
                Spacer(Modifier.height(8.dp))
            }
            if (canFp) {
                if (hasPw) {
                    TextButton(onClick = { authenticate() }) { Text("Dùng vân tay") }
                } else {
                    Button(onClick = { authenticate() }) { Text("Dùng vân tay") }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun VaultScreen() {
        var query by remember { mutableStateOf("") }
        var edit by remember { mutableStateOf<Entry?>(null) }
        var toDelete by remember { mutableStateOf<Entry?>(null) }
        var showExport by remember { mutableStateOf(false) }
        var showSetPw by remember { mutableStateOf(false) }
        var showTimeout by remember { mutableStateOf(false) }
        var menu by remember { mutableStateOf(false) }

        val timeoutLabel =
            TimeoutOptions.firstOrNull { it.first == lockTimeout }?.second ?: "Sau 5 phút"

        val shown = list
            .filter {
                query.isBlank() ||
                    it.name.contains(query, ignoreCase = true) ||
                    it.username.contains(query, ignoreCase = true)
            }
            .sortedBy { it.name.lowercase() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Mật Khẩu") },
                    actions = {
                        IconButton(onClick = { lockNow() }) {
                            Icon(Icons.Default.Lock, "Khóa")
                        }
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, "Menu")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Sao lưu (xuất file)") },
                                onClick = { menu = false; showExport = true }
                            )
                            DropdownMenuItem(
                                text = { Text("Khôi phục (nhập file)") },
                                onClick = {
                                    menu = false
                                    skipLock = true
                                    openDoc.launch(arrayOf("*/*"))
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (hasPw) "Đổi mật khẩu đăng nhập"
                                        else "Đặt mật khẩu đăng nhập"
                                    )
                                },
                                onClick = { menu = false; showSetPw = true }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (fpEnabled) "Tắt mở khóa vân tay"
                                        else "Bật mở khóa vân tay"
                                    )
                                },
                                onClick = {
                                    menu = false
                                    if (fpEnabled && !hasPw) {
                                        toast("Hãy đặt mật khẩu đăng nhập trước khi tắt vân tay")
                                    } else {
                                        fpEnabled = !fpEnabled
                                        appLock.setFingerprintEnabled(fpEnabled)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Tự khóa: $timeoutLabel") },
                                onClick = { menu = false; showTimeout = true }
                            )
                        }
                    }
                )
            },
            floatingActionButton = {
                FloatingActionButton(onClick = {
                    edit = Entry(name = "", username = "", password = "", note = "")
                }) { Icon(Icons.Default.Add, "Thêm") }
            }
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .padding(horizontal = 16.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Tìm kiếm") },
                    leadingIcon = { Icon(Icons.Default.Search, null) }
                )
                Spacer(Modifier.height(8.dp))
                if (shown.isEmpty()) {
                    Text(
                        if (list.isEmpty()) "Chưa có mục nào. Bấm + để thêm." else "Không tìm thấy.",
                        Modifier.padding(16.dp)
                    )
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    items(shown, key = { it.id }) { e ->
                        EntryCard(e, onEdit = { edit = e }, onDelete = { toDelete = e })
                    }
                }
            }
        }

        edit?.let { e ->
            EditDialog(
                e,
                onDismiss = { edit = null },
                onSave = { saved ->
                    safely {
                        vault.upsert(saved)
                        refresh()
                    }
                    edit = null
                }
            )
        }

        toDelete?.let { e ->
            AlertDialog(
                onDismissRequest = { toDelete = null },
                title = { Text("Xóa mục?") },
                text = { Text("Xóa \"${e.name}\"? Không thể hoàn tác.") },
                confirmButton = {
                    TextButton(onClick = {
                        safely {
                            vault.delete(e.id)
                            refresh()
                        }
                        toDelete = null
                    }) { Text("Xóa") }
                },
                dismissButton = {
                    TextButton(onClick = { toDelete = null }) { Text("Hủy") }
                }
            )
        }

        if (showTimeout) {
            AlertDialog(
                onDismissRequest = { showTimeout = false },
                title = { Text("Tự khóa app") },
                text = {
                    Column {
                        for ((ms, label) in TimeoutOptions) {
                            TextButton(onClick = {
                                lockTimeout = ms
                                appLock.setLockTimeoutMs(ms)
                                showTimeout = false
                            }) {
                                Text(if (lockTimeout == ms) "✓ $label" else label)
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showTimeout = false }) { Text("Đóng") }
                }
            )
        }

        if (showExport) {
            PasswordDialog(
                title = "Đặt mật khẩu chủ cho file sao lưu",
                label = "Mật khẩu chủ (ít nhất 6 ký tự)",
                confirm = true,
                onDismiss = { showExport = false }
            ) { pw ->
                showExport = false
                exportPassword = pw.toCharArray()
                skipLock = true
                createDoc.launch("matkhau-sao-luu.mkb")
            }
        }

        if (showSetPw) {
            PasswordDialog(
                title = if (hasPw) "Đổi mật khẩu đăng nhập" else "Đặt mật khẩu đăng nhập",
                label = "Mật khẩu đăng nhập (ít nhất 6 ký tự)",
                confirm = true,
                onDismiss = { showSetPw = false }
            ) { pw ->
                showSetPw = false
                val chars = pw.toCharArray()
                appLock.setPassword(chars)
                chars.fill('0')
                hasPw = true
                toast("Đã lưu mật khẩu đăng nhập")
            }
        }

        pendingImportUri?.let { uri ->
            PasswordDialog(
                title = "Nhập mật khẩu chủ của file",
                label = "Mật khẩu chủ (ít nhất 6 ký tự)",
                confirm = false,
                onDismiss = { pendingImportUri = null }
            ) { pw ->
                pendingImportUri = null
                doImport(uri, pw.toCharArray())
            }
        }
    }

    @Composable
    private fun EntryCard(e: Entry, onEdit: () -> Unit, onDelete: () -> Unit) {
        var show by remember { mutableStateOf(false) }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                if (e.username.isNotEmpty()) {
                    Text(e.username, style = MaterialTheme.typography.bodyMedium)
                }
                Text(
                    if (show) e.password else "••••••••",
                    style = MaterialTheme.typography.bodyLarge
                )
                if (show && e.note.isNotEmpty()) {
                    Text(e.note, style = MaterialTheme.typography.bodySmall)
                }
                Row {
                    IconButton(onClick = { show = !show }) {
                        Icon(
                            if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            "Hiện/ẩn"
                        )
                    }
                    IconButton(onClick = {
                        copy(e.password)
                        toast("Đã sao chép mật khẩu")
                    }) { Icon(Icons.Default.ContentCopy, "Sao chép") }
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Sửa") }
                    IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, "Xóa") }
                }
            }
        }
    }

    @Composable
    private fun EditDialog(e: Entry, onDismiss: () -> Unit, onSave: (Entry) -> Unit) {
        var name by remember { mutableStateOf(e.name) }
        var username by remember { mutableStateOf(e.username) }
        var password by remember { mutableStateOf(e.password) }
        var note by remember { mutableStateOf(e.note) }
        var show by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(if (e.name.isEmpty()) "Thêm mục" else "Sửa mục") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Tên (vd: Facebook)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Tài khoản") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Mật khẩu") },
                        singleLine = true,
                        visualTransformation =
                            if (show) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { show = !show }) {
                                Icon(
                                    if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    "Hiện/ẩn"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Ghi chú") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onSave(
                            e.copy(
                                name = name.trim(),
                                username = username.trim(),
                                password = password,
                                note = note
                            )
                        )
                    }
                ) { Text("Lưu") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
        )
    }

    @Composable
    private fun PasswordDialog(
        title: String,
        label: String,
        confirm: Boolean,
        onDismiss: () -> Unit,
        onOk: (String) -> Unit
    ) {
        var pw by remember { mutableStateOf("") }
        var pw2 by remember { mutableStateOf("") }
        val valid = pw.length >= 6 && (!confirm || pw == pw2)

        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = {
                Column {
                    OutlinedTextField(
                        value = pw,
                        onValueChange = { pw = it },
                        label = { Text(label) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (confirm) {
                        OutlinedTextField(
                            value = pw2,
                            onValueChange = { pw2 = it },
                            label = { Text("Nhập lại mật khẩu") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = { onOk(pw) }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
        )
    }
}

private val TimeoutOptions = listOf(
    0L to "Ngay khi thoát app",
    60_000L to "Sau 1 phút",
    300_000L to "Sau 5 phút",
    -1L to "Không bao giờ"
)

private val BlackColors = darkColorScheme(
    primary = Color(0xFF90CAF9),
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color.White,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1E),
    onSurfaceVariant = Color(0xFFCCCCCC),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1C1C1E),
    surfaceContainerHighest = Color(0xFF242426)
)
