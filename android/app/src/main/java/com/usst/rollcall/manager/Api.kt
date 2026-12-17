package com.usst.rollcall.manager

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

const val DEFAULT_SERVER_URL = "http://100.87.67.76:8787"

class ApiException(message: String, val statusCode: Int = 0) : Exception(message)

class UnauthorizedException : Exception("会话已失效，请重新登录")

data class RadarLocationInfo(
    val latitude: Double,
    val longitude: Double,
    val accuracy: Double = 35.0,
)

data class SignInfo(
    val enabled: Boolean,
    val numberEnabled: Boolean,
    val radarEnabled: Boolean,
    val latitude: Double?,
    val longitude: Double?,
    val accuracy: Double,
    val radarLocations: Map<String, RadarLocationInfo> = emptyMap(),
)

data class RollcallInfo(
    val key: String,
    val courseId: String?,
    val courseTitle: String,
    val typeLabel: String,
    val status: String?,
    val isExpired: Boolean,
    val actionable: Boolean,
    val signStatus: String?,
    val signMessage: String?,
    val firstSeenAt: String?,
    val lastSeenAt: String?,
)

data class EventInfo(
    val key: String,
    val courseId: String?,
    val courseTitle: String,
    val typeLabel: String,
    val status: String?,
    val firstSeenAt: String?,
    val lastSeenAt: String?,
    val signStatus: String?,
    val signMessage: String?,
)

data class AccountSummary(
    val id: String,
    val name: String,
    val username: String,
    val enabled: Boolean,
    val loginEnabled: Boolean,
    val hasPassword: Boolean,
    val hasSession: Boolean,
    val sessionUpdatedAt: String?,
    val sign: SignInfo,
    val activeWindow: Boolean,
    val lastPollAt: String?,
    val lastError: String?,
    val rollcalls: List<RollcallInfo>,
    val events: List<EventInfo> = emptyList(),
)

private fun JSONObject.optNullableDouble(key: String): Double? =
    if (isNull(key)) null else optDouble(key)

private fun JSONArray.mapObjects(transform: (JSONObject) -> Unit) {
    for (i in 0 until length()) {
        val item = optJSONObject(i)
        if (item != null) transform(item)
    }
}

object JsonParser {
    fun parseRollcall(o: JSONObject) = RollcallInfo(
        key = o.optString("key"),
        courseId = if (o.isNull("course_id")) null else o.optString("course_id"),
        courseTitle = o.optString("course_title", "未知课程"),
        typeLabel = o.optString("type_label", "未知类型"),
        status = if (o.isNull("status")) null else o.optString("status"),
        isExpired = o.optBoolean("is_expired", false),
        actionable = o.optBoolean("actionable", false),
        signStatus = if (o.isNull("sign_status")) null else o.optString("sign_status"),
        signMessage = if (o.isNull("sign_message")) null else o.optString("sign_message"),
        firstSeenAt = if (o.isNull("first_seen_at")) null else o.optString("first_seen_at"),
        lastSeenAt = if (o.isNull("last_seen_at")) null else o.optString("last_seen_at"),
    )

    fun parseEvent(o: JSONObject) = EventInfo(
        key = o.optString("key"),
        courseId = if (o.isNull("course_id")) null else o.optString("course_id"),
        courseTitle = o.optString("course_title", "未知课程"),
        typeLabel = o.optString("type_label", "未知类型"),
        status = if (o.isNull("status")) null else o.optString("status"),
        firstSeenAt = if (o.isNull("first_seen_at")) null else o.optString("first_seen_at"),
        lastSeenAt = if (o.isNull("last_seen_at")) null else o.optString("last_seen_at"),
        signStatus = if (o.isNull("sign_status")) null else o.optString("sign_status"),
        signMessage = if (o.isNull("sign_message")) null else o.optString("sign_message"),
    )

    fun parseSign(o: JSONObject): SignInfo {
        val radarLocations = mutableMapOf<String, RadarLocationInfo>()
        o.optJSONObject("radar_locations")?.let { locations ->
            val keys = locations.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = locations.optJSONObject(key) ?: continue
                val lat = item.optNullableDouble("latitude") ?: continue
                val lon = item.optNullableDouble("longitude") ?: continue
                radarLocations[key] = RadarLocationInfo(lat, lon, item.optDouble("accuracy", 35.0))
            }
        }
        return SignInfo(
            enabled = o.optBoolean("enabled", false),
            numberEnabled = o.optBoolean("number_enabled", false),
            radarEnabled = o.optBoolean("radar_enabled", false),
            latitude = o.optNullableDouble("latitude"),
            longitude = o.optNullableDouble("longitude"),
            accuracy = o.optDouble("accuracy", 35.0),
            radarLocations = radarLocations,
        )
    }

    fun parseAccount(o: JSONObject): AccountSummary {
        val rollcalls = mutableListOf<RollcallInfo>()
        o.optJSONArray("rollcalls")?.mapObjects { rollcalls.add(parseRollcall(it)) }
        val events = mutableListOf<EventInfo>()
        o.optJSONArray("events")?.mapObjects { events.add(parseEvent(it)) }
        return AccountSummary(
            id = o.optString("id"),
            name = o.optString("name", o.optString("id")),
            username = o.optString("username"),
            enabled = o.optBoolean("enabled", false),
            loginEnabled = o.optBoolean("login_enabled", false),
            hasPassword = o.optBoolean("has_password", false),
            hasSession = o.optBoolean("has_session", false),
            sessionUpdatedAt = if (o.isNull("session_updated_at")) null else o.optString("session_updated_at"),
            sign = parseSign(o.optJSONObject("sign") ?: JSONObject()),
            activeWindow = o.optBoolean("active_window", false),
            lastPollAt = if (o.isNull("last_poll_at")) null else o.optString("last_poll_at"),
            lastError = if (o.isNull("last_error")) null else o.optString("last_error"),
            rollcalls = rollcalls,
            events = events,
        )
    }
}

class ApiClient(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("usst_manager", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server_url", DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
        private set(value) {
            prefs.edit().putString("server_url", value).apply()
        }

    private var cookie: String?
        get() = prefs.getString("cookie", null)
        set(value) {
            prefs.edit().putString("cookie", value).apply()
        }

    fun hasSession(): Boolean = !cookie.isNullOrBlank()

    var rememberedPassword: String?
        get() = prefs.getString("remembered_password", null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove("remembered_password").putBoolean("auto_login", false).apply()
            } else {
                prefs.edit().putString("remembered_password", value).apply()
            }
        }

    var autoLogin: Boolean
        get() = prefs.getBoolean("auto_login", false)
        set(value) {
            prefs.edit().putBoolean("auto_login", value).apply()
        }

    fun clearSession() {
        cookie = null
    }

    fun normalizeServer(input: String): String {
        var url = input.trim()
        if (url.isEmpty()) url = DEFAULT_SERVER_URL
        if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
        return url.trimEnd('/')
    }

    private fun extractDetail(text: String?, fallback: String): String {
        if (text.isNullOrBlank()) return fallback
        return try {
            val obj = JSONObject(text)
            val detail = obj.opt("detail")
            when (detail) {
                is String -> detail
                null -> fallback
                else -> detail.toString()
            }
        } catch (_: Exception) {
            text.take(200)
        }
    }

    private fun openConnection(
        method: String,
        path: String,
        body: JSONObject?,
        includeCookie: Boolean,
        timeoutMs: Int,
    ): HttpURLConnection {
        val conn = URL(serverUrl + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 10000
        conn.readTimeout = timeoutMs
        conn.setRequestProperty("Accept", "application/json")
        if (includeCookie) {
            cookie?.let { conn.setRequestProperty("Cookie", it) }
        }
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = body.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
        }
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String {
        val code = conn.responseCode
        if (code == 204) return ""
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    }

    private fun collectCookies(conn: HttpURLConnection): List<String> {
        val result = mutableListOf<String>()
        for ((key, values) in conn.headerFields) {
            if (key != null && key.equals("Set-Cookie", ignoreCase = true)) {
                result.addAll(values)
            }
        }
        return result
    }

    suspend fun login(serverInput: String, password: String) = withContext(Dispatchers.IO) {
        val normalized = normalizeServer(serverInput)
        serverUrl = normalized
        val conn = openConnection(
            "POST",
            "/api/login",
            JSONObject().put("password", password),
            includeCookie = false,
            timeoutMs = 20000,
        )
        try {
            val code = conn.responseCode
            val text = readBody(conn)
            if (code !in 200..299) {
                throw ApiException(extractDetail(text, "登录失败（HTTP $code）"), code)
            }
            val token = collectCookies(conn)
                .firstOrNull { it.startsWith("usst_session=") }
                ?.substringBefore(";")
            if (token.isNullOrBlank()) {
                throw ApiException("服务端未返回会话 Cookie")
            }
            cookie = token
        } finally {
            conn.disconnect()
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        try {
            if (hasSession()) {
                val conn = openConnection("POST", "/api/logout", null, includeCookie = true, timeoutMs = 10000)
                try {
                    conn.responseCode
                    readBody(conn)
                } finally {
                    conn.disconnect()
                }
            }
        } catch (_: Exception) {
            // 本地会话无论如何都清除
        } finally {
            clearSession()
        }
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        timeoutMs: Int = 30000,
    ): String = withContext(Dispatchers.IO) {
        val conn = openConnection(method, path, body, includeCookie = true, timeoutMs = timeoutMs)
        try {
            val code = conn.responseCode
            val text = readBody(conn)
            when {
                code == 401 -> throw UnauthorizedException()
                code !in 200..299 -> throw ApiException(extractDetail(text, "请求失败（HTTP $code）"), code)
                else -> text
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun listAccounts(): List<AccountSummary> {
        val text = request("GET", "/api/accounts")
        val arr = JSONObject(text).optJSONArray("accounts") ?: JSONArray()
        val result = mutableListOf<AccountSummary>()
        arr.mapObjects { result.add(JsonParser.parseAccount(it)) }
        return result
    }

    suspend fun getAccount(id: String): AccountSummary {
        val text = request("GET", "/api/accounts/$id")
        return JsonParser.parseAccount(JSONObject(text))
    }

    suspend fun createAccount(body: JSONObject): AccountSummary {
        val text = request("POST", "/api/accounts", body)
        return JsonParser.parseAccount(JSONObject(text))
    }

    suspend fun updateAccount(id: String, body: JSONObject): AccountSummary {
        val text = request("PUT", "/api/accounts/$id", body)
        return JsonParser.parseAccount(JSONObject(text))
    }

    suspend fun deleteAccount(id: String) {
        request("DELETE", "/api/accounts/$id")
    }

    suspend fun manualLogin(id: String): JSONObject {
        val text = request("POST", "/api/accounts/$id/login", null, timeoutMs = 45000)
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    suspend fun manualSign(id: String): JSONObject {
        val text = request("POST", "/api/accounts/$id/sign", null, timeoutMs = 60000)
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }
}
