package com.usst.rollcall.manager

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val api = ApiClient(applicationContext)
        setContent {
            MaterialTheme {
                AppRoot(api)
            }
        }
    }
}

sealed interface Screen {
    data object Login : Screen
    data object AccountList : Screen
    data class Detail(val accountId: String) : Screen
    data object Create : Screen
}

@Composable
fun AppRoot(api: ApiClient) {
    var screen by remember {
        mutableStateOf<Screen>(
            if (api.autoLogin && api.hasSession()) Screen.AccountList else Screen.Login,
        )
    }
    var allowAutoLogin by remember { mutableStateOf(true) }
    val goLogin: () -> Unit = {
        allowAutoLogin = false
        api.clearSession()
        screen = Screen.Login
    }
    when (val current = screen) {
        Screen.Login -> LoginScreen(
            api = api,
            allowAutoLogin = allowAutoLogin,
            onLoggedIn = { screen = Screen.AccountList },
        )
        Screen.AccountList -> AccountListScreen(
            api = api,
            onOpen = { screen = Screen.Detail(it) },
            onCreate = { screen = Screen.Create },
            onUnauthorized = goLogin,
            onLoggedOut = goLogin,
        )
        is Screen.Detail -> AccountDetailScreen(
            api = api,
            accountId = current.accountId,
            onBack = { screen = Screen.AccountList },
            onUnauthorized = goLogin,
        )
        Screen.Create -> AccountCreateScreen(
            api = api,
            onBack = { screen = Screen.AccountList },
            onCreated = { screen = Screen.AccountList },
            onUnauthorized = goLogin,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(api: ApiClient, allowAutoLogin: Boolean = true, onLoggedIn: () -> Unit) {
    val initialHostPort = remember { parseServerHostPort(api.serverUrl) }
    var host by remember { mutableStateOf(initialHostPort.first) }
    var port by remember { mutableStateOf(initialHostPort.second) }
    var password by remember { mutableStateOf(api.rememberedPassword ?: "") }
    var rememberPassword by remember { mutableStateOf(!api.rememberedPassword.isNullOrBlank()) }
    var autoLogin by remember { mutableStateOf(api.autoLogin) }
    var message by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun serverUrl(): String {
        val cleanedHost = host.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        val cleanedPort = port.trim().ifBlank { "8787" }
        return "http://$cleanedHost:$cleanedPort"
    }

    fun submit(passwordValue: String = password) {
        if (loading) return
        loading = true
        message = null
        scope.launch {
            try {
                api.login(serverUrl(), passwordValue)
                api.rememberedPassword = if (rememberPassword) passwordValue else null
                api.autoLogin = rememberPassword && autoLogin
                onLoggedIn()
            } catch (e: Exception) {
                message = e.message ?: "登录失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        val saved = api.rememberedPassword
        if (allowAutoLogin && autoLogin && rememberPassword && !saved.isNullOrBlank()) {
            submit(saved)
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("USST 签到管理") }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("管理员登录", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("服务器 IP / 地址") },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it },
                    label = { Text("端口") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("管理员口令") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = rememberPassword,
                    onCheckedChange = { checked ->
                        rememberPassword = checked
                        if (!checked) {
                            autoLogin = false
                        }
                    },
                )
                Text("记住口令")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = autoLogin && rememberPassword,
                    onCheckedChange = { checked ->
                        autoLogin = checked
                        if (checked) {
                            rememberPassword = true
                        }
                    },
                    enabled = rememberPassword,
                )
                Text(
                    "自动登录",
                    color = if (rememberPassword) Color.Unspecified else Color.Gray,
                )
            }
            message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = { submit() },
                enabled = !loading && password.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text("登录")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountListScreen(
    api: ApiClient,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
    onUnauthorized: () -> Unit,
    onLoggedOut: () -> Unit,
) {
    var accounts by remember { mutableStateOf<List<AccountSummary>?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        try {
            accounts = api.listAccounts()
            errorText = null
        } catch (_: UnauthorizedException) {
            onUnauthorized()
        } catch (e: Exception) {
            errorText = e.message ?: "加载失败"
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            refresh()
            delay(5000)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("签到管理") },
                actions = {
                    TextButton(onClick = {
                        scope.launch {
                            api.logout()
                            onLoggedOut()
                        }
                    }) {
                        Text("退出")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onCreate) {
                Icon(Icons.Default.Add, contentDescription = "添加账号")
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    refresh()
                    refreshing = false
                }
            },
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            val list = accounts
            when {
                list == null && errorText == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(errorText ?: "加载失败", color = MaterialTheme.colorScheme.error)
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    errorText?.let { error ->
                        item { Text("刷新失败：$error", color = MaterialTheme.colorScheme.error) }
                    }
                    if (list.isEmpty()) {
                        item { Text("还没有学生账号，点右下角 + 添加", color = Color.Gray) }
                    }
                    items(list, key = { it.id }) { account ->
                        AccountCard(account, onClick = { onOpen(account.id) })
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }
}

@Composable
fun StatusBadge(text: String, container: Color, content: Color) {
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun RollcallStatusText(rollcall: RollcallInfo): Pair<String, Color> {
    return when (rollcall.signStatus) {
        "success" -> "签到成功" to Color(0xFF2E7D32)
        "failed" -> "签到失败" to Color(0xFFC62828)
        "skipped" -> "未执行" to Color.Gray
        else -> if (rollcall.actionable) "待签到" to Color(0xFFEF6C00) else "无需签到" to Color.Gray
    }
}

@Composable
fun AccountCard(account: AccountSummary, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    account.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (!account.enabled) {
                    StatusBadge("已停用", MaterialTheme.colorScheme.surfaceVariant, Color.Gray)
                } else if (account.hasSession) {
                    StatusBadge("已登录", Color(0xFFE8F5E9), Color(0xFF2E7D32))
                } else {
                    StatusBadge("未登录", Color(0xFFFFF3E0), Color(0xFFEF6C00))
                }
            }
            Text(
                "学号 ${account.username.ifBlank { "未填写" }} · 自动签到${if (account.sign.enabled) "开" else "关"}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
            account.lastError?.let { error ->
                Text("检查异常：$error", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (account.rollcalls.isEmpty()) {
                if (account.lastError == null) {
                    Text("当前无签到", style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                }
            } else {
                account.rollcalls.forEach { rollcall ->
                    val (label, color) = RollcallStatusText(rollcall)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "${rollcall.courseTitle}（${rollcall.typeLabel}）",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(label, color = color, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Text(
                "最近检查：${formatTime(account.lastPollAt) ?: "尚未检查"}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountDetailScreen(
    api: ApiClient,
    accountId: String,
    onBack: () -> Unit,
    onUnauthorized: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var live by remember { mutableStateOf<AccountSummary?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var enabled by remember { mutableStateOf(true) }
    var signEnabled by remember { mutableStateOf(true) }
    var numberEnabled by remember { mutableStateOf(true) }
    var radarEnabled by remember { mutableStateOf(false) }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var accuracy by remember { mutableStateOf("35") }
    var initialized by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var radarLocations by remember { mutableStateOf<Map<String, RadarLocationInfo>>(emptyMap()) }
    var mapTarget by remember { mutableStateOf<MapTarget?>(null) }
    var autoSaveMessage by remember { mutableStateOf<String?>(null) }
    var autoSaveIsError by remember { mutableStateOf(false) }

    fun applyToForm(account: AccountSummary) {
        name = account.name
        username = account.username
        enabled = account.enabled
        signEnabled = account.sign.enabled
        numberEnabled = account.sign.numberEnabled
        radarEnabled = account.sign.radarEnabled
        latitude = account.sign.latitude?.toString() ?: ""
        longitude = account.sign.longitude?.toString() ?: ""
        accuracy = account.sign.accuracy.toString()
        radarLocations = account.sign.radarLocations
        initialized = true
    }

    suspend fun load() {
        try {
            val account = api.getAccount(accountId)
            live = account
            loadError = null
            if (!initialized) applyToForm(account)
        } catch (_: UnauthorizedException) {
            onUnauthorized()
        } catch (e: Exception) {
            loadError = e.message ?: "加载失败"
        }
    }

    LaunchedEffect(accountId) {
        while (true) {
            load()
            delay(5000)
        }
    }

    fun locationsJsonOf(locations: Map<String, RadarLocationInfo>): JSONObject {
        val obj = JSONObject()
        locations.forEach { (key, loc) ->
            obj.put(
                key,
                JSONObject()
                    .put("latitude", loc.latitude)
                    .put("longitude", loc.longitude)
                    .put("accuracy", loc.accuracy),
            )
        }
        return obj
    }

    fun autoSave(body: JSONObject, onFailure: (() -> Unit)? = null) {
        autoSaveMessage = null
        scope.launch {
            try {
                val updated = api.updateAccount(accountId, body)
                live = updated.copy(events = live?.events ?: emptyList())
                if (body.has("radar_locations")) {
                    radarLocations = updated.sign.radarLocations
                }
                autoSaveIsError = false
                autoSaveMessage = "已自动保存"
            } catch (_: UnauthorizedException) {
                onUnauthorized()
            } catch (e: Exception) {
                onFailure?.invoke()
                autoSaveIsError = true
                autoSaveMessage = e.message ?: "自动保存失败"
            }
        }
    }

    fun save() {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val body = JSONObject()
                    .put("name", name)
                    .put("username", username)
                if (password.isNotBlank()) body.put("password", password)
                val updated = api.updateAccount(accountId, body)
                live = updated.copy(events = live?.events ?: emptyList())
                password = ""
                messageIsError = false
                message = "基本信息已保存"
            } catch (_: UnauthorizedException) {
                onUnauthorized()
            } catch (e: Exception) {
                messageIsError = true
                message = e.message ?: "保存失败"
            } finally {
                busy = false
            }
        }
    }

    fun doLogin() {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val obj = api.manualLogin(accountId)
                val success = obj.optBoolean("success", false)
                val profile = obj.optString("profile_name").ifBlank { obj.optString("profile_id") }
                messageIsError = !success
                message = if (success) {
                    "登录成功${if (profile.isNotBlank()) "：$profile" else ""}"
                } else {
                    "登录失败：${obj.optString("message")}"
                }
                load()
            } catch (_: UnauthorizedException) {
                onUnauthorized()
            } catch (e: Exception) {
                messageIsError = true
                message = e.message ?: "登录失败"
            } finally {
                busy = false
            }
        }
    }

    fun doSign() {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val obj = api.manualSign(accountId)
                val results = obj.optJSONArray("results")
                if (results == null || results.length() == 0) {
                    messageIsError = false
                    message = obj.optString("message").ifBlank { "当前没有签到任务" }
                } else {
                    val lines = mutableListOf<String>()
                    var anyFailure = false
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val success = item.optBoolean("success", false)
                        val attempted = item.optBoolean("attempted", false)
                        val label = if (success) "成功" else if (attempted) "失败" else "未执行"
                        if (!success) anyFailure = true
                        lines.add("${item.optString("course_title")}：$label（${item.optString("message")}）")
                    }
                    messageIsError = anyFailure
                    message = lines.joinToString("\n")
                }
                load()
            } catch (_: UnauthorizedException) {
                onUnauthorized()
            } catch (e: Exception) {
                messageIsError = true
                message = e.message ?: "签到失败"
            } finally {
                busy = false
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除账号") },
            text = { Text("确定删除「${name}」吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    scope.launch {
                        try {
                            api.deleteAccount(accountId)
                            onBack()
                        } catch (_: UnauthorizedException) {
                            onUnauthorized()
                        } catch (e: Exception) {
                            messageIsError = true
                            message = e.message ?: "删除失败"
                        }
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            },
        )
    }

    BackHandler(enabled = mapTarget == null) { onBack() }

    val activeMapTarget = mapTarget
    if (activeMapTarget != null) {
        val initial: Pair<Double, Double>? = if (activeMapTarget.courseKey == null) {
            val lat = latitude.trim().toDoubleOrNull()
            val lon = longitude.trim().toDoubleOrNull()
            if (lat != null && lon != null) lat to lon else null
        } else {
            radarLocations[activeMapTarget.courseKey]?.let { it.latitude to it.longitude }
        }
        MapPickerScreen(
            title = activeMapTarget.title,
            initialLat = initial?.first,
            initialLon = initial?.second,
            onBack = { mapTarget = null },
            onConfirm = { lat, lon ->
                if (activeMapTarget.courseKey == null) {
                    val previousLatitude = latitude
                    val previousLongitude = longitude
                    latitude = String.format(Locale.US, "%.6f", lat)
                    longitude = String.format(Locale.US, "%.6f", lon)
                    val accuracyValue = accuracy.trim().toDoubleOrNull() ?: 35.0
                    autoSave(
                        JSONObject()
                            .put("latitude", lat)
                            .put("longitude", lon)
                            .put("accuracy", accuracyValue),
                    ) {
                        latitude = previousLatitude
                        longitude = previousLongitude
                    }
                } else {
                    val previousLocations = radarLocations
                    val accuracyValue = radarLocations[activeMapTarget.courseKey]?.accuracy ?: 35.0
                    val updatedLocations = radarLocations + (
                        activeMapTarget.courseKey to RadarLocationInfo(lat, lon, accuracyValue)
                        )
                    radarLocations = updatedLocations
                    autoSave(JSONObject().put("radar_locations", locationsJsonOf(updatedLocations))) {
                        radarLocations = previousLocations
                    }
                }
                mapTarget = null
            },
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(live?.name ?: "账号详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    load()
                    refreshing = false
                }
            },
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
            loadError?.let { Text("加载失败：$it", color = MaterialTheme.colorScheme.error) }
            live?.let { account ->
                StatusSection(account)
                Text("基本信息", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(username, { username = it }, label = { Text("学号") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    password,
                    { password = it },
                    label = { Text("新密码（留空表示不修改）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { save() }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("保存") }
                    OutlinedButton(onClick = { doLogin() }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("立即登录") }
                    OutlinedButton(onClick = { doSign() }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("立即签到") }
                }
                message?.let {
                    Text(
                        it,
                        color = if (messageIsError) MaterialTheme.colorScheme.error else Color(0xFF1565C0),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("签到配置", style = MaterialTheme.typography.titleMedium)
                SwitchRow("启用账号", enabled) { checked ->
                    val previous = enabled
                    enabled = checked
                    autoSave(JSONObject().put("enabled", checked)) { enabled = previous }
                }
                SwitchRow("自动签到", signEnabled) { checked ->
                    val previous = signEnabled
                    signEnabled = checked
                    autoSave(JSONObject().put("sign_enabled", checked)) { signEnabled = previous }
                }
                SwitchRow("数字签到", numberEnabled) { checked ->
                    val previous = numberEnabled
                    numberEnabled = checked
                    autoSave(JSONObject().put("number_enabled", checked)) { numberEnabled = previous }
                }
                SwitchRow("雷达签到", radarEnabled) { checked ->
                    val previous = radarEnabled
                    radarEnabled = checked
                    autoSave(JSONObject().put("radar_enabled", checked)) { radarEnabled = previous }
                }
                autoSaveMessage?.let {
                    Text(
                        it,
                        color = if (autoSaveIsError) MaterialTheme.colorScheme.error else Color(0xFF1565C0),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("雷达签到位置", style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val defaultLat = latitude.trim().toDoubleOrNull()
                    val defaultLon = longitude.trim().toDoubleOrNull()
                    Column(Modifier.weight(1f)) {
                        Text("默认位置（未单独配置的课程使用）", style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (defaultLat != null && defaultLon != null) {
                                String.format(Locale.US, "%.6f, %.6f", defaultLat, defaultLon)
                            } else {
                                "未设置"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (defaultLat != null && defaultLon != null) Color(0xFF2E7D32) else Color.Gray,
                        )
                    }
                    TextButton(onClick = { mapTarget = MapTarget(null, "默认位置") }) { Text("地图选点") }
                }
                val radarCourses = remember(live) {
                    val seen = linkedMapOf<String, String>()
                    live?.rollcalls?.filter { it.typeLabel == "雷达签到" }?.forEach { rollcall ->
                        val key = rollcall.courseId?.takeIf { it.isNotBlank() } ?: rollcall.courseTitle
                        seen[key] = rollcall.courseTitle
                    }
                    live?.events?.filter { it.typeLabel == "雷达签到" }?.forEach { event ->
                        val key = event.courseId?.takeIf { it.isNotBlank() } ?: event.courseTitle
                        seen.putIfAbsent(key, event.courseTitle)
                    }
                    seen.toList()
                }
                if (radarCourses.isEmpty()) {
                    Text(
                        "暂无历史雷达签到课程；出现雷达签到后会列在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray,
                    )
                } else {
                    radarCourses.forEach { (courseKey, courseTitle) ->
                        val location = radarLocations[courseKey]
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(courseTitle, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    if (location != null) {
                                        String.format(Locale.US, "%.6f, %.6f", location.latitude, location.longitude)
                                    } else {
                                        "未设置"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (location != null) Color(0xFF2E7D32) else Color.Gray,
                                )
                            }
                            TextButton(onClick = { mapTarget = MapTarget(courseKey, courseTitle) }) { Text("地图选点") }
                        }
                    }
                }
                TextButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.align(Alignment.Start),
                ) {
                    Text("删除账号", color = MaterialTheme.colorScheme.error)
                }
                HorizontalDivider()
                Text("最近签到记录", style = MaterialTheme.typography.titleMedium)
                if (account.events.isEmpty()) {
                    Text("暂无记录", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                } else {
                    account.events.take(20).forEach { event ->
                        EventRow(event)
                    }
                }
            }
            }
        }
    }
}

@Composable
fun StatusSection(account: AccountSummary) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (account.enabled) "监控中" else "已停用",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusBadge(
                    if (account.hasSession) "已登录" else "未登录",
                    if (account.hasSession) Color(0xFFE8F5E9) else Color(0xFFFFF3E0),
                    if (account.hasSession) Color(0xFF2E7D32) else Color(0xFFEF6C00),
                )
            }
            Text(
                "学号：${account.username.ifBlank { "未填写" }} · 自动签到：${if (account.sign.enabled) "开" else "关"}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
            Text(
                "最近检查：${formatTime(account.lastPollAt) ?: "尚未检查"}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray,
            )
            account.lastError?.let {
                Text("检查异常：$it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (account.rollcalls.isEmpty()) {
                if (account.lastError == null) {
                    Text("当前无签到", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                account.rollcalls.forEach { rollcall ->
                    val (label, color) = RollcallStatusText(rollcall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${rollcall.courseTitle}（${rollcall.typeLabel}）",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(label, color = color, style = MaterialTheme.typography.bodySmall)
                    }
                    rollcall.signMessage?.let {
                        Text("说明：$it", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
            }
        }
    }
}

@Composable
fun EventRow(event: EventInfo) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${event.courseTitle}（${event.typeLabel}）",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            val (label, color) = when (event.signStatus) {
                "success" -> "签到成功" to Color(0xFF2E7D32)
                "failed" -> "签到失败" to Color(0xFFC62828)
                "skipped" -> "未执行" to Color.Gray
                else -> "未签到" to Color.Gray
            }
            Text(label, color = color, style = MaterialTheme.typography.labelSmall)
        }
        Text(formatTime(event.lastSeenAt) ?: "", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountCreateScreen(
    api: ApiClient,
    onBack: () -> Unit,
    onCreated: () -> Unit,
    onUnauthorized: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var signEnabled by remember { mutableStateOf(true) }
    var radarEnabled by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    fun submit() {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                val body = JSONObject()
                    .put("name", name)
                    .put("username", username)
                    .put("password", password)
                    .put("enabled", true)
                    .put("sign_enabled", signEnabled)
                    .put("number_enabled", true)
                    .put("radar_enabled", radarEnabled)
                api.createAccount(body)
                onCreated()
            } catch (_: UnauthorizedException) {
                onUnauthorized()
            } catch (e: Exception) {
                message = e.message ?: "创建失败"
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("添加学生账号") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(name, { name = it }, label = { Text("名称（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(username, { username = it }, label = { Text("学号") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                password,
                { password = it },
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow("自动签到", signEnabled) { signEnabled = it }
            SwitchRow("雷达签到", radarEnabled) { radarEnabled = it }
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = { submit() },
                enabled = !busy && username.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("创建")
            }
        }
    }
}

data class MapTarget(val courseKey: String?, val title: String)

class MapBridge(private val pickListener: (Double, Double) -> Unit) {
    @JavascriptInterface
    fun onLocation(lat: Double, lon: Double) {
        pickListener(lat, lon)
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapPickerScreen(
    title: String,
    initialLat: Double?,
    initialLon: Double?,
    onBack: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
) {
    val startLat = initialLat ?: 31.2923
    val startLon = initialLon ?: 121.5565
    var picked by remember { mutableStateOf(startLat to startLon) }
    var pageError by remember { mutableStateOf<String?>(null) }
    val appContext = LocalContext.current.applicationContext
    val mapHtml = remember {
        appContext.assets.open("map.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            settings.userAgentString = settings.userAgentString.replace("; wv", "")
                            addJavascriptInterface(
                                MapBridge { lat, lon ->
                                    Handler(Looper.getMainLooper()).post {
                                        picked = lat to lon
                                    }
                                },
                                "AndroidBridge",
                            )
                            webViewClient = object : WebViewClient() {
                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError,
                                ) {
                                    if (request.isForMainFrame) {
                                        pageError = error.description?.toString() ?: "地图页面加载失败"
                                    }
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    super.onPageFinished(view, url)
                                    val script = String.format(
                                        Locale.US,
                                        "window.initMap(%.6f, %.6f);",
                                        startLat,
                                        startLon,
                                    )
                                    view.evaluateJavascript(script, null)
                                }
                            }
                            loadDataWithBaseURL("https://map.local/", mapHtml, "text/html", "utf-8", null)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                pageError?.let { error ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("地图加载失败：$error", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    String.format(Locale.US, "纬度 %.6f，经度 %.6f", picked.first, picked.second),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text("取消") }
                    Button(
                        onClick = { onConfirm(picked.first, picked.second) },
                        modifier = Modifier.weight(1f),
                    ) { Text("确定") }
                }
            }
        }
    }
}

fun parseServerHostPort(url: String): Pair<String, String> {
    return try {
        val uri = java.net.URI(url.trim())
        val host = uri.host?.takeIf { it.isNotBlank() } ?: "100.87.67.76"
        val port = if (uri.port > 0) uri.port.toString() else "8787"
        host to port
    } catch (_: Exception) {
        "100.87.67.76" to "8787"
    }
}

fun formatTime(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return try {
        val instant = OffsetDateTime.parse(iso).toInstant()
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").format(instant.atZone(ZoneId.systemDefault()))
    } catch (_: Exception) {
        iso
    }
}
