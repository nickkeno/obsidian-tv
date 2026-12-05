package tv.obsidian.home.system

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import dadb.InstallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

sealed class AdbStatus {
    object Unknown : AdbStatus()
    data class Connecting(val host: String) : AdbStatus()
    data class Connected(val host: String) : AdbStatus()
    data class Failed(val message: String) : AdbStatus()
}

/**
 * Talks to the TV's own ADB (Developer Options > ADB debugging) so Obsidian can grant itself permissions
 * and disable bloat without a computer. The first connection pops up "Allow USB debugging?" on the TV:
 * pick "Always allow".
 *
 * Some Fire OS builds refuse ADB from the TV to itself on 127.0.0.1 but accept it on the TV's own
 * network address, so both are tried, and the real reason each one failed is kept for the Settings screen.
 */
class AdbManager(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
    private val priv = File(dir, "adbkey")
    private val pub = File(dir, "adbkey.pub")
    private val mutex = Mutex()
    private var conn: Dadb? = null
    private var goodHost: String? = null

    private val _status = MutableStateFlow<AdbStatus>(AdbStatus.Unknown)
    val status: StateFlow<AdbStatus> = _status

    private fun keys(): AdbKeyPair {
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    private fun hosts(): List<String> =
        listOfNotNull(goodHost, "127.0.0.1", Net.lanIp(), "localhost").distinct()

    private fun connect(): Dadb {
        conn?.let { return it }
        val kp = keys()
        val failures = mutableListOf<String>()
        for (host in hosts()) {
            _status.value = AdbStatus.Connecting(host)
            EventLog.add("adb: trying $host:5555")
            try {
                // Long read timeout: the first time, the TV waits for you to press "Allow".
                val d = Dadb.create(host, 5555, kp, connectTimeout = 4_000, socketTimeout = 60_000)
                val probe = d.shell("echo ok")
                if (probe.output.trim() == "ok") {
                    conn = d
                    goodHost = host
                    _status.value = AdbStatus.Connected(host)
                    EventLog.add("adb: connected via $host")
                    return d
                }
                d.close()
                failures += "$host: unexpected reply"
            } catch (e: Exception) {
                val why = explain(e)
                EventLog.add("adb: $host failed: $why")
                failures += "$host: $why"
            }
        }
        val refusedEverywhere = failures.all { it.contains("refused", true) }
        val msg = if (refusedEverywhere) "ADB isn't listening. Turn on Settings > My Fire TV > Developer Options > ADB debugging."
        else "Couldn't connect. " + failures.joinToString(" · ")
        _status.value = AdbStatus.Failed(msg)
        throw IllegalStateException(msg)
    }

    /** dadb wraps the real problem ("handshake failed"); dig out the innermost cause. */
    private fun explain(e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.take(6).toList()
        val root = chain.last()
        val top = chain.first()
        val rootText = "${root.javaClass.simpleName}${root.message?.let { ": $it" } ?: ""}"
        return if (root === top) rootText else "${top.message} ← $rootText"
    }

    /** Runs a shell command as the ADB "shell" user and returns stdout+stderr. */
    suspend fun shell(cmd: String): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val hadConn = conn != null
            try {
                connect().shell(cmd).allOutput.trim()
            } catch (e: Exception) {
                // Only a connection that used to work is worth one retry (TV slept, adbd restarted).
                runCatching { conn?.close() }
                conn = null
                if (!hadConn) throw e
                connect().shell(cmd).allOutput.trim()
            }.also { EventLog.add("adb: $cmd -> ${it.take(120)}") }
        }
    }

    /** Installs an APK through ADB (no confirmation screen). Installing Obsidian itself restarts it. */
    suspend fun install(file: File): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val r = connect().install(file, "-r")
            EventLog.add("adb install ${file.name}: $r")
            r is InstallResult.Success
        }
    }

    /** True when ADB is known to work right now, without starting a slow connection attempt. */
    val isConnected get() = conn != null

    suspend fun test(): Boolean = runCatching { shell("echo ok") == "ok" }.getOrDefault(false)
}
