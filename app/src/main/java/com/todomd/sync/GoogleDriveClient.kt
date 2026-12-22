package com.todomd.sync

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class GoogleDriveClient(private val context: Context) {
    companion object {
        private const val SCOPE = "oauth2:https://www.googleapis.com/auth/drive.appdata"
        private const val BACKUP_FILE_NAME = "backup_todomd.enc"
        private const val CONNECT_TIMEOUT = 15000
        private const val READ_TIMEOUT = 30000
    }

    suspend fun getAccessToken(account: Account): String = withContext(Dispatchers.IO) {
        GoogleAuthUtil.getToken(context, account, SCOPE)
    }

    suspend fun findBackupFileId(token: String): String? = withContext(Dispatchers.IO) {
        val query = URLEncoder.encode("name = '$BACKUP_FILE_NAME' and 'appDataFolder' in parents and trashed = false", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=$query&fields=files(id,name,modifiedTime)")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val files = JSONObject(body).optJSONArray("files") ?: return@withContext null
            if (files.length() > 0) files.getJSONObject(0).getString("id") else null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun downloadBackup(token: String, fileId: String): ByteArray = withContext(Dispatchers.IO) {
        val url = URL("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT
            readTimeout = READ_TIMEOUT
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                throw IllegalStateException("Ошибка загрузки из Drive: HTTP ${conn.responseCode} $err".trim())
            }
            readStream(conn.inputStream)
        } finally {
            conn.disconnect()
        }
    }

    suspend fun uploadBackup(token: String, data: ByteArray): String = withContext(Dispatchers.IO) {
        val existingId = findBackupFileId(token)
        if (existingId != null) {
            val url = URL("https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=media")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "PATCH"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/octet-stream")
                doOutput = true
            }
            try {
                conn.outputStream.use { it.write(data) }
                if (conn.responseCode !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    throw IllegalStateException("Ошибка обновления бэкапа: HTTP ${conn.responseCode} $err".trim())
                }
                existingId
            } finally {
                conn.disconnect()
            }
        } else {
            val boundary = "==TODOMD_BOUNDARY=="
            val url = URL("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
                doOutput = true
            }

            val meta = JSONObject().apply {
                put("name", BACKUP_FILE_NAME)
                put("parents", org.json.JSONArray().put("appDataFolder"))
            }.toString()

            try {
                conn.outputStream.buffered().use { out ->
                    val newline = "\r\n".toByteArray(Charsets.UTF_8)
                    out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                    out.write("Content-Type: application/json; charset=UTF-8\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(meta.toByteArray(Charsets.UTF_8))
                    out.write(newline)
                    out.write("--$boundary\r\n".toByteArray(Charsets.UTF_8))
                    out.write("Content-Type: application/octet-stream\r\n\r\n".toByteArray(Charsets.UTF_8))
                    out.write(data)
                    out.write(newline)
                    out.write("--$boundary--\r\n".toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                if (conn.responseCode !in 200..299) {
                    val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    throw IllegalStateException("Ошибка создания бэкапа: HTTP ${conn.responseCode} $err".trim())
                }
                val res = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                res.getString("id")
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun readStream(input: InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
