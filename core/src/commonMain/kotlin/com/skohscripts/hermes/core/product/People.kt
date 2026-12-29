package com.skohscripts.hermes.core.product

/** An account (product R32): a [username] at the API address of its [tracker], whatever the project. */
data class Account(val tracker: String, val username: String)

/** What was said of two accounts (product R74): whether they are the [same] person, and the [day]. */
data class AnsweredAccounts(val one: Account, val other: Account, val same: Boolean, val day: String) {
    val pair: Set<Account> get() = setOf(one, other)
}

/** Two accounts that may be those of one person (product R32), by their username or, when not [byUsername], by their displayed name. */
data class PersonProposal(val one: Account, val other: Account, val byUsername: Boolean)

/** The username of the account of a robot, which is nobody's (product R32); a GitLab one goes on after "_bot". */
private val ROBOT = Regex("""\[bot]$|^(project|group)_\d+_bot""")

val Account.isRobot: Boolean get() = ROBOT.containsMatchIn(username)

/** The displayed names to keep of [accounts], each a username and its name, by username (product R32): none that may be an e-mail address. */
fun displayedNames(accounts: List<Pair<String?, String?>>): Map<String, String> = accounts.mapNotNull { (username, name) ->
    val kept = name?.trim()?.takeIf { it.isNotEmpty() && '@' !in it }
    if (username.isNullOrEmpty() || kept == null) null else username to kept
}.toMap()

/** The people that the [answers] make of the accounts (product R32, R74): an account that nothing joins to another is one person. */
class People(answers: List<AnsweredAccounts> = emptyList()) {
    private val apart = answers.filterNot { it.same }.map { it.pair }
    private val tied: Map<Account, Set<Account>> = groupsOf(answers.filter { it.same }.map { it.pair }).flatMap { group -> group.map { it to group } }.toMap()

    // Two people taken for one is worse than one counted twice: a group that holds two accounts said apart joins nobody.
    private val persons = tied.filterValues(::isOnePerson)

    private fun isOnePerson(group: Set<Account>) = apart.none(group::containsAll)

    /** Every account of the person of [account]. */
    fun of(account: Account): Set<Account> = persons[account] ?: setOf(account)

    /** Whether saying that [one] and [other] are one person would make them one, which it does not when two of the accounts that it ties are said apart (product R74). */
    fun mayJoin(one: Account, other: Account): Boolean = isOnePerson((tied[one] ?: setOf(one)) + (tied[other] ?: setOf(other)))

    /** The accounts that may be those of one person among those of [names], each with its displayed name (product R32): the same usernames first, one proposal at most for two people. */
    fun proposals(names: Map<Account, String?>): List<PersonProposal> {
        fun pairs(byUsername: Boolean, text: (Account) -> String) = names.keys.filterNot { it.isRobot }.groupBy { compared(text(it)) }
            .filterKeys { it.any(Char::isLetterOrDigit) }.values
            .flatMap { alike -> alike.flatMapIndexed { place, one -> alike.drop(place + 1).map { PersonProposal(one, it, byUsername) } } }
        return (pairs(true) { it.username }.filter { it.one.tracker != it.other.tracker } + pairs(false) { names[it].orEmpty() })
            .filter { it.other !in of(it.one) && mayJoin(it.one, it.other) }
            .distinctBy { setOf(of(it.one), of(it.other)) }
    }

    /** How a report writes the person of each of its [accounts], in their order, two people never being written alike (product R75); [places] names the trackers of an account. */
    fun written(accounts: List<Account>, places: (Account) -> String): Map<Account, String> {
        val borne = accounts.groupBy { it.username }
        fun name(one: Account) = if (of(one).containsAll(borne.getValue(one.username))) one.username else "${one.username} · ${places(one)}"
        return accounts.groupBy(::of).values.flatMap { own ->
            val names = own.map(::name).distinct()
            val text = names.first() + if (names.size > 1) names.drop(1).joinToString(prefix = " (", postfix = ")") else ""
            own.map { it to text }
        }.toMap()
    }
}
