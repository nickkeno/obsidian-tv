package tv.obsidian.home.system

import java.net.Inet4Address
import java.net.NetworkInterface

object Net {
    /** The TV's address on the home network (Wi-Fi or Ethernet), e.g. 10.0.0.137. */
    fun lanIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    } catch (e: Exception) {
        null
    }
}
