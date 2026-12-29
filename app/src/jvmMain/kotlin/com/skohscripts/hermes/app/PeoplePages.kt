package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.People
import com.skohscripts.hermes.core.product.PersonProposal
import com.skohscripts.hermes.core.product.isRobot
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FORM
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.br
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.ul
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** The address of the answers about people (product § Interfaces), and their place on "Product". */
private const val PEOPLE_PAGE = "/product/people"
private const val PEOPLE = "people"

/** How many proposals "Product" shows (product R44). */
private const val PEOPLE_SHOWN = 20

/** The setting of a project of a product that keeps the displayed names of its assignees, by username (storage R34). */
private const val NAMES = "people.names"

/** Whether the viewer of this call says who is who (product R74): a shared view never has the right. */
internal val ApplicationCall.saysWhoIsWho: Boolean get() = viewer.let { it == null || Permission.ADMIN_SETTINGS in it.permissions }

/** Keeps the displayed names of the assignees of the [items] that a refresh read of the tracker [of], in the place of the last ones (product R32); none in a product of one tracker, nor of one that the report leaves out. */
internal fun LocalStore.keepNames(of: Reached, items: List<WorkItem>) {
    val settings = of.profile.deliveryTracker
    val names = if (of.name != null && Part.REPORT in settings.parts) buildMap { for (item in items) putAll(item.assigneeNames) } else emptyMap()
    if (names.isNotEmpty() || setting(settings.apiUrl, settings.project, NAMES) != null) saveSetting(settings.apiUrl, settings.project, NAMES, Json.encodeToString(names))
}

private fun LocalStore.names(settings: DeliveryTrackerSettings): Map<String, String> =
    setting(settings.apiUrl, settings.project, NAMES)?.let { runCatching { Json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()

/** What was said of the accounts at the addresses of the [product], the last answer last (product R74); nothing with one tracker (R2). */
internal fun LocalStore.answersOnPeople(product: List<Reached>): List<AnsweredAccounts> {
    if (product.size < 2) return emptyList()
    val addresses = product.map { it.profile.deliveryTracker.apiUrl }.toSet()
    return personAnswers().filter { it.one.tracker in addresses && it.other.tracker in addresses }
}

/** How an account is written with the names of the trackers at its address, among [trackers]: "ana · app" (product R75). */
private fun Account.written(trackers: List<Reached>) = "$username · ${places(trackers)}"

/** The names of those of the [trackers] where the account is, as the report writes them (product R75). */
internal fun Account.places(trackers: List<Reached>) = trackers.filter { it.profile.deliveryTracker.apiUrl == tracker }.joinToString { it.name.orEmpty() }

/** Who works in several trackers, as "Product" shows it (product R44): the accounts of the [trackers], each with its displayed name when it is known, and the [answers] given. */
internal class WhoIsWho(val trackers: List<Reached>, val accounts: Map<Account, String?>, val answers: List<AnsweredAccounts>) {
    val people = People(answers)
    val proposals: List<PersonProposal> = people.proposals(accounts)

    /** The value of an account in a form: "app ana", by the first tracker of its address. */
    fun value(account: Account) = "${trackers.first { it.profile.deliveryTracker.apiUrl == account.tracker }.name} ${account.username}"
}

/** The accounts of the assignees of the cached [items], tracker after tracker (product R32), and what was said of them. */
internal fun LocalStore.whoIsWho(items: Map<Reached, List<WorkItem>>): WhoIsWho {
    val accounts = buildMap<Account, String?> {
        for ((one, all) in items) {
            val settings = one.profile.deliveryTracker
            if (Part.REPORT !in settings.parts) continue
            val names = names(settings)
            for (username in all.flatMap { it.assignees }.distinct().sorted()) Account(settings.apiUrl, username).let { put(it, names[username] ?: get(it)) }
        }
    }
    return WhoIsWho(items.keys.toList(), accounts.filterKeys { !it.isRobot }, answersOnPeople(items.keys.toList()))
}

/** The answers about the people of the product of the [trackers] (product R74); none is there with one tracker (R2). */
internal fun Route.peoplePages(trackers: List<Reached>, store: LocalStore, notice: Notice, today: () -> LocalDate) {
    // Two answers at once could each be right alone, and wrong together.
    val answering = Mutex()

    /** Keeps what the [form] says of two accounts, or takes an answer back: the end of the key of the notice, and the two accounts. */
    fun answer(form: Parameters): Pair<String, List<Account>> {
        val accounts = form.getAll("account").orEmpty().mapNotNull { value ->
            trackers.firstOrNull { it.name == value.substringBefore(' ') }?.let { Account(it.profile.deliveryTracker.apiUrl, value.substringAfter(' ')) }
        }
        val (one, other) = accounts.takeIf { it.size == 2 } ?: return "gone" to accounts
        val who = store.whoIsWho(trackers.associateWith { store.workItemsOf(it) })
        val same = form["answer"] == "same"
        val done = when (form["answer"]) {
            "back" -> if (who.answers.none { it.pair == accounts.toSet() }) "gone" else "back".also { store.forgetPerson(one, other) }
            "same" -> if (!who.accounts.keys.containsAll(accounts)) "gone" else if (other in who.people.of(one)) "already" else if (!who.people.mayJoin(one, other)) "refused" else "same"
            "apart" -> if (who.proposals.none { setOf(it.one, it.other) == accounts.toSet() }) "gone" else "apart"
            else -> "gone"
        }
        if (done == "same" || done == "apart") store.answerPerson(AnsweredAccounts(one, other, same, "${today()}"))
        return done to accounts
    }

    post(PEOPLE_PAGE) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (trackers.size < 2) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val (done, accounts) = answering.withLock { withContext(Dispatchers.IO) { answer(form) } }
        if (done == "gone") notice.set(message("productRelease.answered"), failed = true)
        else notice.set(message("people.done.$done", accounts.joinToString(", ") { it.written(trackers) }), failed = done == "refused" || done == "already")
        call.seeOther("/product#$PEOPLE")
    }
}

/** What "Product" shows to who says who is who (product R44, R74): the proposals, two accounts to join by hand, and the answers given. */
internal fun FlowContent.whoIsWho(who: WhoIsWho) {
    if (who.proposals.isEmpty()) {
        h2 { +message("people.table") }
        empty(message("people.none"), id = PEOPLE)
    } else {
        proposalTable(who)
    }
    if (who.accounts.size > 1) fold("people-by-hand", message("people.byHand"), message("people.byHand.holds")) {
        form(action = PEOPLE_PAGE, method = FormMethod.post, classes = "controls") {
            for (which in listOf("first", "second")) label {
                +"${message("people.$which")} "
                select {
                    name = "account"
                    required = true
                    option {
                        value = ""
                        +message("people.choose")
                    }
                    for ((account, name) in who.accounts) option {
                        value = who.value(account)
                        +(account.written(who.trackers) + name?.let { " ($it)" }.orEmpty())
                    }
                }
            }
            answerButton("same", message("people.same"))
        }
    }
    if (who.answers.isNotEmpty()) fold("people-answers", message("people.answers", who.answers.size), message("people.answers.holds")) {
        ul {
            for (answer in who.answers.asReversed()) li {
                account(who, answer.one)
                +" ${message(if (answer.same) "people.said.same" else "people.said.apart")} "
                account(who, answer.other)
                +" · ${answer.day} "
                form(action = PEOPLE_PAGE, method = FormMethod.post) {
                    accounts(who, answer.one, answer.other)
                    answerButton("back", message("productRelease.takeBack"), who, answer.one, answer.other)
                }
            }
        }
    }
}

private fun FlowContent.account(who: WhoIsWho, account: Account) {
    span(MONO) { +account.written(who.trackers) }
    who.accounts[account]?.let { +" $it" }
}

private fun FORM.accounts(who: WhoIsWho, vararg accounts: Account) {
    for (account in accounts) hiddenInput(name = "account") { value = who.value(account) }
}

private fun FORM.answerButton(value: String, text: String, who: WhoIsWho? = null, vararg accounts: Account) = button(type = ButtonType.submit, name = "answer") {
    this.value = value
    if (who != null) attributes["aria-label"] = "$text${colon()}${accounts.joinToString(", ") { it.written(who.trackers) }}"
    +text
}

private fun FlowContent.proposalTable(who: WhoIsWho) {
    val shown = who.proposals.take(PEOPLE_SHOWN)
    val columns = listOf(
        Column<PersonProposal>(message("people.column.accounts"), Kind.MAIN) { one ->
            listOf(one.one, one.other).forEachIndexed { index, account ->
                if (index > 0) br
                // All that the answer would join, the account of the proposal first.
                (listOf(account) + (who.people.of(account) - account)).forEachIndexed { place, own ->
                    if (place > 0) +", "
                    account(who, own)
                }
            }
        },
        Column(message("sameWork.column.why"), Kind.TEXT, 2) { +message(if (it.byUsername) "people.why.username" else "people.why.name") },
        Column(message("productRelease.column.answer"), Kind.CONTROLS) { one ->
            form(action = PEOPLE_PAGE, method = FormMethod.post, classes = "controls") {
                accounts(who, one.one, one.other)
                answerButton("same", message("people.same"), who, one.one, one.other)
                answerButton("apart", message("people.apart"), who, one.one, one.other)
            }
        },
    )
    dataTable(columns, shown, caption = message("people.table"), id = PEOPLE)
    note { +listOfNotNull(message("people.more", who.proposals.size, shown.size).takeIf { who.proposals.size > shown.size }, message("people.note")).joinToString(" ") }
}
