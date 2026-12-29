package com.skohscripts.hermes.core.product

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PeopleTest {
    private fun app(username: String) = Account("https://app.example.org", username)
    private fun lib(username: String) = Account("https://lib.example.org", username)
    private fun site(username: String) = Account("https://site.example.org", username)
    private fun same(one: Account, other: Account) = AnsweredAccounts(one, other, same = true, "2026-03-17")
    private fun apart(one: Account, other: Account) = AnsweredAccounts(one, other, same = false, "2026-03-17")
    private fun places(account: Account) = account.tracker.substringAfter("//").substringBefore(".")
    private fun said(account: Account) = "${places(account)} ${account.username}"

    private fun proposed(names: Map<Account, String?>, vararg answers: AnsweredAccounts) =
        People(answers.toList()).proposals(names).map { "${said(it.one)}, ${said(it.other)}${if (it.byUsername) "" else " by name"}" }

    private fun written(accounts: List<Account>, vararg answers: AnsweredAccounts) = People(answers.toList()).written(accounts, ::places).map { "${said(it.key)}: ${it.value}" }

    /** product R32: the same username at two addresses is proposed first, then the same displayed name, at one address too, written in whatever way; never a robot, nor a name without a letter; a name that three accounts bear makes a proposal for each two; one proposal at most for two people. */
    @Test
    fun proposesTheAccountsOfOneName() {
        assertEquals(
            listOf("app sam, lib Sam", "app ana, lib ana-m by name"),
            proposed(mapOf(app("ana") to "Ána Martin", app("sam") to null, lib("ana-m") to "ana-martin", lib("Sam") to null, lib("kim") to "Kim")),
        )
        assertEquals(listOf("app ana, app ana2 by name"), proposed(mapOf(app("ana") to "Ana Martin", app("ana2") to "Ana Martin")))
        assertEquals(emptyList(), proposed(mapOf(app("ana-m") to "Ana", app("anam") to "Anam")), "two usernames of one address are two accounts")
        assertEquals(emptyList(), proposed(mapOf(app("a") to "-", lib("b") to "-", app("c") to null, lib("d") to "")))
        val robots = listOf("release[bot]", "project_7_bot", "project_7_bot_0a1b", "group_12_bot_9f")
        assertEquals(emptyList(), proposed(robots.flatMap { listOf(app(it) to "Release", lib(it) to "Release") }.toMap()))
        assertEquals(1, proposed(mapOf(app("project_bot") to null, lib("project_bot") to null)).size, "a person may have that name")
        val three = mapOf(app("ana") to "Ana", lib("ana") to "Ana", site("ana") to "Ana")
        assertEquals(listOf("app ana, lib ana", "app ana, site ana", "lib ana, site ana"), proposed(three))
        assertEquals(listOf("app ana, site ana"), proposed(three, same(app("ana"), lib("ana"))), "one question about the person and the account left")
        assertEquals(listOf("app ana, site ana", "lib ana, site ana"), proposed(three, apart(lib("ana"), app("ana"))))
    }

    /** product R32: a displayed name that may be an e-mail address is dropped, as an empty one and one without a username. */
    @Test
    fun keepsNoAddress() =
        assertEquals(mapOf("ana" to "Ana Martin"), displayedNames(listOf("ana" to " Ana Martin ", "sam" to "sam@example.org", "kim" to " ", "lee" to null, null to "Nobody", "" to "Nobody")))

    /** product R74: confirmations add up; one that would tie two accounts said apart joins nobody, whatever the order of the answers, and is not to be kept, nor proposed; taking one answer back undoes that one. */
    @Test
    fun joinsNoRefusedPair() {
        val chain = listOf(same(app("ana"), lib("ana-m")), same(lib("ana-m"), site("am")))
        assertEquals(setOf(app("ana"), lib("ana-m"), site("am")), People(chain).of(site("am")))
        assertEquals(setOf(app("ana"), lib("ana-m")), People(chain.take(1)).of(app("ana")))
        val refused = apart(site("am"), app("ana"))
        for (answers in listOf(chain + refused, listOf(refused) + chain)) for (one in listOf(app("ana"), lib("ana-m"), site("am"))) assertEquals(setOf(one), People(answers).of(one))
        assertFalse(People(chain.take(1) + refused).mayJoin(lib("ana-m"), site("am")))
        assertFalse(People(listOf(refused)).mayJoin(app("ana"), site("am")))
        assertTrue(People(chain.take(1)).mayJoin(lib("ana-m"), site("am")))
        assertEquals(emptyList(), proposed(mapOf(app("ana") to "Ana", lib("ana-m") to "Ana", site("am") to "Ana"), *chain.take(1).toTypedArray(), refused))
    }

    /** product R75: a person is written by the username of their first account, then the others in brackets; a username that two people have says its trackers, so that two people are never written alike, even when one of them is joined with another account. */
    @Test
    fun namesThePeopleOfAReport() {
        val accounts = listOf(app("ana"), app("sam"), lib("ana"), lib("ana-m"), site("am"))
        assertEquals(listOf("app ana: ana · app", "app sam: sam", "lib ana: ana · lib", "lib ana-m: ana-m", "site am: am"), written(accounts).sortedBy { line -> accounts.indexOfFirst { line.startsWith("${said(it)}:") } })
        val three = written(accounts, same(app("ana"), lib("ana-m")), same(lib("ana-m"), site("am"))).toSet()
        assertEquals(setOf("app ana: ana · app (ana-m, am)", "lib ana-m: ana · app (ana-m, am)", "site am: ana · app (ana-m, am)", "app sam: sam", "lib ana: ana · lib"), three)
        assertEquals(setOf("app ana: ana", "lib ana: ana"), written(listOf(app("ana"), lib("ana")), same(app("ana"), lib("ana"))).toSet())
        // The account that ties two others may be in no tracker shown.
        assertEquals(setOf("app ana: ana (am)", "site am: ana (am)"), written(listOf(app("ana"), site("am")), same(app("ana"), lib("ana-m")), same(lib("ana-m"), site("am"))).toSet())
    }
}
