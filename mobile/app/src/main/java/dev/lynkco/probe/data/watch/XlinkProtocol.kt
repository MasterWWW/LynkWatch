package dev.lynkco.probe.data.watch


import org.json.JSONObject

// Health can wrap a business payload as a JSON object or a JSON string.
fun pingId(raw: String?): String? = runCatching {
    var obj = JSONObject(raw?.takeIf { it.length <= 4096 } ?: return@runCatching null)
    repeat(3) {
        if (obj.optString("type") == "PING") {
            return@runCatching obj.optString("id").takeIf { it.matches(Regex("[0-9]{8}")) }
        }
        obj = JSONObject((obj.opt("msg") ?: obj.opt("data") ?: return@runCatching null).toString())
    }
    null
}.getOrNull()

fun pongBody(id: String): String {
    require(id.matches(Regex("[0-9]{8}")))
    return JSONObject().put("type", "PONG").put("id", id).toString()
}
