package com.theveloper.pixelplay.presentation.spoken.auth

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.audiobookshelf.AudiobookshelfRepository
import com.theveloper.pixelplay.data.helper.HelperRepository
import com.theveloper.pixelplay.ui.theme.GoogleSansRounded
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import javax.inject.Inject

sealed interface ConnectState {
    data object Idle : ConnectState
    data object Loading : ConnectState
    data class Success(val label: String) : ConnectState
    data class Error(val message: String) : ConnectState
}

// ───────────────────────────── Audiobookshelf

@HiltViewModel
class AudiobookshelfLoginViewModel @Inject constructor(
    val repository: AudiobookshelfRepository
) : ViewModel() {
    private val _state = MutableStateFlow<ConnectState>(ConnectState.Idle)
    val state: StateFlow<ConnectState> = _state.asStateFlow()

    fun login(server: String, backup: String, username: String, password: String) {
        if (_state.value is ConnectState.Loading) return
        _state.value = ConnectState.Loading
        viewModelScope.launch {
            _state.value = repository.login(server, backup.ifBlank { null }, username, password).fold(
                onSuccess = { ConnectState.Success(it) },
                onFailure = { ConnectState.Error(it.message ?: "Couldn't connect") }
            )
        }
    }

    fun clearError() { if (_state.value is ConnectState.Error) _state.value = ConnectState.Idle }
}

@AndroidEntryPoint
class AudiobookshelfLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixelPlayTheme {
                val vm: AudiobookshelfLoginViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                var server by remember { mutableStateOf(vm.repository.serverUrl ?: "") }
                var backup by remember { mutableStateOf(vm.repository.backupUrl ?: "") }
                var username by remember { mutableStateOf(vm.repository.username ?: "") }
                var password by remember { mutableStateOf("") }
                ServerLoginScreen(
                    title = "Audiobookshelf",
                    subtitle = "Audiobooks, Podcasts and Listening progress",
                    info = "Use your Tailscale address first. Add your home (LAN) address as a backup; the app uses it when the Tailscale address doesn't answer. Listening progress syncs both ways with the server.",
                    icon = Icons.Rounded.CloudQueue,
                    fields = listOf(
                        LoginField("Server address", "https://name.tailnet.ts.net:8443", "Main address (Tailscale)", server, { server = it }, Icons.Rounded.CloudQueue, KeyboardType.Uri),
                        LoginField("Backup address (optional)", "http://192.168.1.10:13378", "Used when the main address doesn't answer", backup, { backup = it }, Icons.Rounded.Home, KeyboardType.Uri),
                        LoginField("Username", "Your Audiobookshelf user", "", username, { username = it }, Icons.Rounded.Person, KeyboardType.Text),
                        LoginField("Password", "Password", "", password, { password = it }, Icons.Rounded.Lock, KeyboardType.Password, secret = true)
                    ),
                    canSubmit = server.isNotBlank() && username.isNotBlank() && password.isNotBlank(),
                    state = state,
                    onSubmit = { vm.login(server, backup, username, password) },
                    onClearError = vm::clearError,
                    onClose = { finish() }
                )
            }
        }
    }
}

// ───────────────────────────── Helper

@HiltViewModel
class HelperLoginViewModel @Inject constructor(
    val repository: HelperRepository
) : ViewModel() {
    private val _state = MutableStateFlow<ConnectState>(ConnectState.Idle)
    val state: StateFlow<ConnectState> = _state.asStateFlow()

    fun connect(url: String, backup: String, token: String) {
        if (_state.value is ConnectState.Loading) return
        _state.value = ConnectState.Loading
        viewModelScope.launch {
            _state.value = repository.connect(url, backup.ifBlank { null }, token).fold(
                onSuccess = { ConnectState.Success("Helper") },
                onFailure = { ConnectState.Error(it.message ?: "Couldn't reach the Helper") }
            )
        }
    }

    fun clearError() { if (_state.value is ConnectState.Error) _state.value = ConnectState.Idle }
}

@AndroidEntryPoint
class HelperLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PixelPlayTheme {
                val vm: HelperLoginViewModel = hiltViewModel()
                val state by vm.state.collectAsStateWithLifecycle()
                var url by remember { mutableStateOf(vm.repository.url ?: "") }
                var backup by remember { mutableStateOf(vm.repository.backupUrl ?: "") }
                var token by remember { mutableStateOf("") }
                ServerLoginScreen(
                    title = "Helper",
                    subtitle = "Gets from AudioBook Bay",
                    info = "The same Helper your flip phone uses. It searches AudioBook Bay and hands books to qBittorrent, which saves them into your Audiobookshelf library. The token is the Helper's slsk.token.",
                    icon = Icons.Rounded.Key,
                    fields = listOf(
                        LoginField("Helper address", "https://name.tailnet.ts.net:1235", "Main address (Tailscale)", url, { url = it }, Icons.Rounded.CloudQueue, KeyboardType.Uri),
                        LoginField("Backup address (optional)", "http://192.168.1.10:1235", "Used when the main address doesn't answer", backup, { backup = it }, Icons.Rounded.Home, KeyboardType.Uri),
                        LoginField("Token", "Helper token", "", token, { token = it }, Icons.Rounded.Key, KeyboardType.Password, secret = true)
                    ),
                    canSubmit = url.isNotBlank() && token.isNotBlank(),
                    state = state,
                    onSubmit = { vm.connect(url, backup, token) },
                    onClearError = vm::clearError,
                    onClose = { finish() }
                )
            }
        }
    }
}

// ───────────────────────────── shared screen (same look as the Navidrome login)

data class LoginField(
    val label: String,
    val placeholder: String,
    val hint: String,
    val value: String,
    val onChange: (String) -> Unit,
    val icon: ImageVector,
    val keyboardType: KeyboardType,
    val secret: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerLoginScreen(
    title: String,
    subtitle: String,
    info: String,
    icon: ImageVector,
    fields: List<LoginField>,
    canSubmit: Boolean,
    state: ConnectState,
    onSubmit: () -> Unit,
    onClearError: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val focus = LocalFocusManager.current
    val isLoading = state is ConnectState.Loading
    val inputShape = AbsoluteSmoothCornerShape(18.dp, 60)

    LaunchedEffect(state) {
        when (state) {
            is ConnectState.Success -> {
                Toast.makeText(context, "Connected to $title", Toast.LENGTH_SHORT).show()
                onClose()
            }
            is ConnectState.Error -> {
                snackbar.showSnackbar(state.message)
                onClearError()
            }
            else -> Unit
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(title, fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    FilledIconButton(
                        modifier = Modifier.padding(start = 6.dp),
                        onClick = onClose,
                        enabled = !isLoading,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(64.dp), tonalElevation = 2.dp) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(34.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.headlineSmall, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            Card(
                shape = AbsoluteSmoothCornerShape(20.dp, 60),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(info, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, fontFamily = GoogleSansRounded)
            }
            Spacer(Modifier.height(24.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = AbsoluteSmoothCornerShape(28.dp, 60),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Details", style = MaterialTheme.typography.titleMedium, fontFamily = GoogleSansRounded, fontWeight = FontWeight.Bold)
                    fields.forEachIndexed { index, f ->
                        LoginTextField(f, enabled = !isLoading, isLast = index == fields.lastIndex, shape = inputShape, onDone = {
                            focus.clearFocus()
                            if (canSubmit) onSubmit()
                        })
                    }
                    val first = fields.firstOrNull()
                    if (first != null && first.keyboardType == KeyboardType.Uri) {
                        FilledTonalButton(
                            onClick = { if (first.value.isBlank()) first.onChange("https://") },
                            enabled = !isLoading && first.value.isBlank(),
                            shape = inputShape
                        ) { Text("Start with https://", fontFamily = GoogleSansRounded, fontWeight = FontWeight.Medium) }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { focus.clearFocus(); onSubmit() },
                enabled = !isLoading && canSubmit,
                shape = AbsoluteSmoothCornerShape(18.dp, 60),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Connecting…", fontFamily = GoogleSansRounded)
                } else {
                    Text("Connect", fontFamily = GoogleSansRounded, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun LoginTextField(
    f: LoginField,
    enabled: Boolean,
    isLast: Boolean,
    shape: AbsoluteSmoothCornerShape,
    onDone: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = f.value,
        onValueChange = f.onChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = true,
        shape = shape,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = GoogleSansRounded),
        label = { Text(f.label, fontFamily = GoogleSansRounded) },
        placeholder = { Text(f.placeholder, fontFamily = GoogleSansRounded) },
        supportingText = if (f.hint.isNotBlank()) ({ Text(f.hint, fontFamily = GoogleSansRounded) }) else null,
        leadingIcon = { Icon(f.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        trailingIcon = if (f.secret) ({
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, contentDescription = if (visible) "Hide" else "Show")
            }
        }) else null,
        visualTransformation = if (f.secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = f.keyboardType, imeAction = if (isLast) ImeAction.Done else ImeAction.Next),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onNext = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) },
            onDone = { onDone() }
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent
        )
    )
}

@Suppress("unused")
@Composable
private fun RowSpacer() = Row { Spacer(Modifier.width(8.dp)) }
