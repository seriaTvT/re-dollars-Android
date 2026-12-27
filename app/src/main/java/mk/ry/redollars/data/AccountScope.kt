package mk.ry.redollars.data

/** An identity token per connection, including re-authentication of the same UID. */
internal class AccountScope(val uid: Long) {
    fun key(name: String) = "account_${uid}_$name"
    fun accepts(request: AccountScope) = uid > 0 && this === request
}
