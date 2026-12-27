package mk.ry.redollars.net

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

enum class AuthCheck { VERIFIED, INVALID, MISMATCH, UNAVAILABLE }

internal fun checkIdentity(code: Int, body: String, expectedUid: Long): AuthCheck {
    if (code == 401) return AuthCheck.INVALID
    if (code !in 200..299) return AuthCheck.UNAVAILABLE
    val obj = runCatching { AppJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
    when ((obj?.get("status") as? JsonPrimitive)?.booleanOrNull) {
        false -> return AuthCheck.INVALID
        null -> return AuthCheck.UNAVAILABLE
        true -> Unit
    }
    val user = obj["user"] as? JsonObject
    val uid = (user?.get("id") as? JsonPrimitive)?.content?.toLongOrNull()
    return when {
        uid == null || uid <= 0 -> AuthCheck.UNAVAILABLE
        uid != expectedUid -> AuthCheck.MISMATCH
        else -> AuthCheck.VERIFIED
    }
}
