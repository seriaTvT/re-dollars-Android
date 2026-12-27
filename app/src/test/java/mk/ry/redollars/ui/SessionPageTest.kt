package mk.ry.redollars.ui

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class SessionPageTest {
    private fun parse(json: String) = parseSession(JsonPrimitive(json).toString())

    @Test fun missingScriptIsNotAnExplicitLogout() {
        assertNull(parseSession("null"))
        assertNull(parse("""{"uid":null,"guest":false}"""))
        assertNull(parse("""{"uid":{},"name":[]}"""))
        assertNull(parse("<html>server unavailable</html>"))
    }

    @Test fun distinguishGuestFromAccount() {
        assertEquals(0L, parse("""{"uid":"0"}""")?.uid)
        assertNotNull(parse("""{"uid":null,"guest":true}"""))
        val session = parse("""{"uid":"12","formhash":"abc","name":"A"}""")
        assertEquals(ParsedSession(12, "A", "abc"), session)
    }
}
