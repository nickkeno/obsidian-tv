package tv.obsidian.home.system

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed class AdbStatus {
    object Unknown : AdbStatus()
    object Connecting : AdbStatus()
    object Connected : AdbStatus()
    data class Failed(val message: String) : AdbStatus()
}

/**
 * Talks to the TV's own ADB (Developer Options > ADB debugging) over localhost, so Obsidian can grant
 * itself permissions and disable bloat without a computer. The first connection pops up
 * "Allow USB debugging?" on the TV: pick "Always allow".
 */
class AdbManager(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
    private val priv = File(dir, "adbkey")
    private val pub = File(dir, "adbkey.pub")
    private val mutex = Mutex()
    private var conn: Dadb? = null

    private val _status = MutableStateFlow<AdbStatus>(AdbStatus.Unknown)
    val status: StateFlow<AdbStatus> = _status

    private fun keys(): AdbKeyPair {
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    private fun connect(): Dadb {
        conn?.let { return it }
        _status.value = AdbStatus.Connecting
        val kp = keys()
        var last: Exception? = null
        for (host in listOf("127.0.0.1", "localhost")) {
            try {
                // Long socket timeout: the first time, the TV waits for you to press "Allow".
                val d = Dadb.create(host, 5555, kp, connectTimeout = 4_000, socketTimeout = 90_000)
                val probe = d.shell("echo ok")
                if (probe.output.trim() == "ok") {
                    conn = d
                    _status.value = AdbStatus.Connected
                    return d
                }
                d.close()
            } catch (e: Exception) {
                last = e
            }
        }
        val msg = when {
            last?.message?.contains("refused", true) == true -> "ADB isn't listening. Turn on Settings > My Fire TV > Developer Options > ADB debugging."
            else -> "Couldn't connect to ADB (${last?.javaClass?.simpleName}: ${last?.message}). Check ADB debugging is on, then accept the prompt on the TV."
        }
        _status.value = AdbStatus.Failed(msg)
        throw IllegalStateException(msg, last)
    }

    /** Runs a shell command as the ADB "shell" user and returns stdout+stderr. */
    suspend fun shell(cmd: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                connect().shell(cmd).allOutput.trim()
            } catch (e: Exception) {
                // Stale connection (TV slept, adbd restarted): retry once with a fresh one.
                runCatching { conn?.close() }
                conn = null
                connect().shell(cmd).allOutput.trim()
            }.also { EventLog.add("adb: $cmd -> ${it.take(120)}") }
        }
    }

    /** Installs an APK through ADB (no confirmation screen). Installing Obsidian itself restarts it. */
    suspend fun install(file: File): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = connect().install(file, "-r")
            EventLog.add("adb install ${file.name}: ${r}")
            r.toString()
        }
    }

    suspend fun test(): Boolean = runCatching { shell("echo ok") == "ok" }.getOrDefault(false)
}
