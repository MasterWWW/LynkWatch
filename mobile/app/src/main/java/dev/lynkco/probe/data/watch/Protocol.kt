package dev.lynkco.probe.data.watch


import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

object Protocol {
    val service: UUID = UUID.fromString("b4d9d260-7762-47f7-84df-6b8d957ae625")
    val exchange: UUID = UUID.fromString("b4d9d261-7762-47f7-84df-6b8d957ae625")
    // Discovery token only. GATT uses the fixed service UUID above.
    private const val prefix = "b4d9d262-7762-47f7-84df-6b8d"
    fun isToken(uuid: UUID) = uuid.toString().startsWith(prefix)
    fun fromToken(uuid: UUID, now: LocalTime): Reply? {
        if (!isToken(uuid)) return null
        return receive(("P" + uuid.toString().takeLast(8)).toByteArray(), now)
    }

    private val request = Regex("P[0-9]{8}")
    private val clock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

    // A single ATT write, even with the default 23-byte MTU.
    data class Reply(val id: String, val time: String) {
        val bytes get() = ("R" + id + time.replace(":", "") + "85").toByteArray(Charsets.US_ASCII)
    }

    fun receive(bytes: ByteArray, now: LocalTime): Reply? {
        if (bytes.size != 9) return null
        val ping = bytes.toString(Charsets.US_ASCII)
        if (!request.matches(ping)) return null
        return Reply(ping.substring(1), now.format(clock))
    }
}
