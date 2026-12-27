package mk.ry.redollars.net

import org.junit.Assert.assertEquals
import org.junit.Test

class AuthCheckTest {
    private fun check(body: String, code: Int = 200) = checkIdentity(code, body, 42)

    @Test fun onlyMatchingIdentityIsValid() {
        assertEquals(AuthCheck.VERIFIED, check("""{"status":true,"user":{"id":42}}"""))
        assertEquals(AuthCheck.VERIFIED, check("""{"status":true,"user":{"id":"42"}}"""))
        assertEquals(AuthCheck.MISMATCH, check("""{"status":true,"user":{"id":43}}"""))
    }

    @Test fun explicitRejectionIsInvalid() {
        assertEquals(AuthCheck.INVALID, check("""{"status":false}"""))
        assertEquals(AuthCheck.INVALID, check("", 401))
    }

    @Test fun transientFailuresPreserveCredentialsWithoutGrantingAccess() {
        assertEquals(AuthCheck.UNAVAILABLE, check("""{"status":false}""", 503))
        for (body in listOf("", "<html>", "{}", """{"status":true}""",
            """{"status":true,"user":{"id":0}}""", """{"user":{"id":42}}""")) {
            assertEquals(AuthCheck.UNAVAILABLE, check(body))
        }
    }
}
