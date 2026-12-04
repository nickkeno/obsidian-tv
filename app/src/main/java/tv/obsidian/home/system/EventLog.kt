package tv.obsidian.home.system

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory log shown on the phone page, handy for debugging the Home button on a new firmware. */
object EventLog {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun add(msg: String) {
        lines.addLast("${fmt.format(Date())}  $msg")
        while (lines.size > 200) lines.removeFirst()
    }

    @Synchronized
    fun all(): List<String> = lines.toList()
}
