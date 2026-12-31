package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import io.ktor.http.HttpMethod

/**
 * What a feature takes from the installation (feature-guide, "When a feature is available"), in the order in which the
 * table gives the reasons (feature-guide R3): the start, the tracker, the profile, the key of the request tracker. [key] is
 * the key of the profile that gives it.
 */
internal enum class Need(val key: String? = null) {
    NOT_A_DEMO,

    /** What "Settings" says of the applications menu (desktop R5). */
    MENU,
    WRITES,

    /** A write to one of the two trackers: to the work items, or the section of the requests. */
    ANY_WRITES,
    HISTORY,
    REQUESTS("requestTracker"),
    DEPENDENCIES("dependencies"),

    /** Without it, HERMES reads no blocker (dependencies R47). */
    HEADINGS("dependencies.headings"),
    THEMES("dependencies.themes"),
    CRITERIA("categorisation"),
    RECORD("learning.record"),

    /** The load by person, off by default (machine-learning R34). */
    LOAD("learning.load"),
    REQUEST_KEY,

    /** A delivery tracker whose work items are taken in "To do" one by one (work-queues R43). */
    TAKEN_ONLY,

    /** A product of several delivery trackers: with one, the feature is not listed at all (product R2). */
    SEVERAL_TRACKERS,
}

/**
 * How one delivery tracker stands for the guide (feature-guide R3, R8): its [profile] and its [tracker] as the start built it,
 * whether it has [noToken], and whether its project was [neverRead]. A token that was stored and waits for the next start
 * ([tokenWaits]) is not asked for again (settings R9), and one that was given for another address has its sentence, [elsewhere] (R17).
 */
internal class TrackerHere(val profile: Profile, val tracker: DeliveryTracker, val noToken: Boolean = false, val tokenWaits: Boolean = false, val neverRead: Boolean = false, val elsewhere: String? = null) {
    val name: String get() = profile.deliveryTracker.name

    /** Whether it gives [need], one of those of a tracker. */
    fun gives(need: Need): Boolean = when (need) {
        Need.WRITES -> tracker.writes
        Need.HISTORY -> Capability.HISTORY in tracker.capabilities
        Need.DEPENDENCIES -> profile.dependencies != null
        Need.HEADINGS -> !profile.dependencies?.headings.isNullOrEmpty()
        Need.THEMES -> profile.dependencies?.themes != null
        Need.CRITERIA -> !profile.categorisation?.criteria.isNullOrEmpty()
        else -> true
    }
}

/** What a feature takes from a tracker, and that another one of the product may give (product R51). */
private val OF_A_TRACKER = setOf(Need.WRITES, Need.HISTORY, Need.DEPENDENCIES, Need.HEADINGS, Need.THEMES, Need.CRITERIA)

/** The part of the steering that a page is about (product R48), which a tracker may be left out of. */
private val PART_OF_PAGE = mapOf(
    "/to-do" to Part.QUEUES, INSIGHTS_PAGE to Part.BACKLOG, "/work-items" to Part.BACKLOG, "/categorisation" to Part.BACKLOG, "/themes" to Part.BACKLOG,
    "/milestones" to Part.RELEASES, "/release-notes" to Part.RELEASES, "/report" to Part.REPORT, LOAD_PAGE to Part.LOAD,
)

/** What reads every tracker, whatever the page where it stands covers. */
private val READS_THEM_ALL = setOf("refresh", "read-history", "take-one", "backlog", "backlog-csv", "closing-chances")

/** What reads the past of a request tracker too, whatever its parts (product R77). */
private const val SIMILAR = "similar-work"

/**
 * How the installation stands for the guide (feature-guide R3, R8): the delivery [trackers] of its product, in their order, its
 * [requests], whether it is a [demo], and whether the page "Settings" offers the entry of the applications [menu] to who asks. A key
 * of the request tracker that was stored and waits for the next start ([keyWaits]) is not asked for again (settings R9); one may have
 * been given for another address ([keyElsewhere], R17).
 */
internal class Here(
    private val trackers: List<TrackerHere>,
    private val requests: RequestTracker? = null,
    private val demo: Boolean = false,
    private val menu: Boolean = false,
    private val keyWaits: Boolean = false,
    /** Whether who asks may be offered the button of the demo, their role aside (desktop R18). */
    val opensDemo: Boolean = false,
    private val keyElsewhere: Boolean = false,
) {
    /** What the trackers share, which the profile of each holds. */
    private val profile = trackers.first().profile
    private val severalTrackers = trackers.size > 1

    /** Whether no tracker has a token: nothing is read (skeleton R8). */
    val noToken = trackers.all { it.noToken }

    /** Whether each token that is missing was stored, and waits for a restart. */
    val tokenWaits = trackers.filter { it.noToken }.let { missing -> missing.isNotEmpty() && missing.all { it.tokenWaits } }

    /** The trackers that nobody gave a token, while HERMES reads others (product R51); none in a product of one. */
    val withoutToken = trackers.filter { severalTrackers && it.noToken && !it.tokenWaits && it.elsewhere == null }.map { it.name }

    /** For who may give them again, the tokens that were given for another address, and serve no tracker (settings R17). */
    val elsewhere = trackers.filter { it.noToken }.mapNotNull { it.elsewhere }
    val neverRead = trackers.all { it.neverRead }

    /** The features that the table lists for this installation: those of a product only there (product R2). */
    fun listed(features: List<Feature>): List<Feature> = features.filter { Need.SEVERAL_TRACKERS !in it.needs || severalTrackers }

    operator fun contains(need: Need): Boolean = when (need) {
        Need.NOT_A_DEMO -> !demo
        Need.MENU -> menu
        Need.ANY_WRITES -> trackers.any { it.tracker.writes } || requests?.writes == true
        Need.REQUESTS -> profile.requestTracker != null
        Need.RECORD -> profile.learning?.record != false
        Need.LOAD -> profile.learning?.load == true
        Need.REQUEST_KEY -> requests != null
        Need.TAKEN_ONLY -> trackers.any { Part.QUEUES !in it.profile.deliveryTracker.parts }
        Need.SEVERAL_TRACKERS -> severalTrackers
        else -> trackers.any { it.gives(need) }
    }

    /** What keeps [feature] from this tracker, one of several (product R51), `null` when nothing does: a need that it does not give, or the page that the profile leaves it out of. */
    private fun TrackerHere.lacks(feature: Feature): String? =
        Need.entries.firstOrNull { it in feature.needs && it in OF_A_TRACKER && !gives(it) }?.let { said(it, this) }
            ?: message("feature.lacks.part").takeIf { PART_OF_PAGE[feature.page]?.let { part -> part !in profile.deliveryTracker.parts } == true && feature.id !in READS_THEM_ALL && !(feature.id == SIMILAR && profile.deliveryTracker.followed) }

    /** The trackers that do not give [feature], each reason with their names (product R51); none in a product of one. */
    fun notFor(feature: Feature): List<String> = if (!severalTrackers) emptyList() else
        trackers.mapNotNull { one -> one.lacks(feature)?.let { it to one.name } }.groupBy({ it.first }, { it.second })
            // A reason starts a sentence elsewhere; "HERMES" keeps its capitals.
            .map { (reason, names) -> message("feature.notFor", names.joinToString(", "), if (reason[1].isLowerCase()) reason.replaceFirstChar(Char::lowercase) else reason) }

    /** The place of [feature] (feature-guide R2): in a product of several trackers, what its page has one of for each is that of the first tracker that gives it (product R51). */
    fun placeOf(feature: Feature): String? = feature.place?.let { place ->
        // The field of a key is where this profile has it (settings R10).
        if (feature.key != null) return profile.settingAddress(feature.key)
        val gives = trackers.firstOrNull { it.lacks(feature) == null && (Need.ANY_WRITES !in feature.needs || it.tracker.writes) }
        if (!severalTrackers || !feature.each) place else gives?.let { "$place-${it.name}" } ?: feature.page
    }

    /** Why [feature] is not available to [viewer], the first reason that holds (feature-guide R3); `null` when it is. */
    fun refuses(feature: Feature, viewer: Viewer?): Reason? {
        fun may(right: Permission) = viewer == null || right in viewer.permissions
        // What the whole product lacks comes before what each of its trackers does (product R51).
        val need = Need.entries.firstOrNull { it in feature.needs && it !in this && !(severalTrackers && it in OF_A_TRACKER) }
        if (need == null && trackers.all { it.lacks(feature) != null }) return Reason(if (severalTrackers) notFor(feature).joinToString(" ") else trackers.single().lacks(feature)!!)
        if (need != null) {
            val settings = when {
                need.key != null && !demo && may(Permission.ADMIN_SETTINGS) -> profile.settingAddress(need.key)
                need == Need.REQUEST_KEY && may(Permission.OWN_SETTINGS) -> "/settings#secrets"
                else -> null
            }
            return Reason(said(need, trackers.first()), settings)
        }
        // The right comes last: whoever asked for it would gain nothing while another reason holds.
        val right = feature.rights.firstOrNull { !may(it) } ?: return null
        return Reason(message("nav.needs", message("permission.${right.key}")))
    }

    private fun said(need: Need, of: TrackerHere): String = when (need) {
        Need.NOT_A_DEMO -> message("feature.lacks.demo")
        Need.MENU -> message("feature.lacks.menu")
        Need.WRITES, Need.ANY_WRITES -> message("feature.lacks.writes")
        Need.HISTORY -> message("feature.lacks.history", of.profile.deliveryTracker.provider)
        Need.REQUESTS -> message("feature.lacks.requests")
        Need.RECORD -> message("feature.lacks.record")
        Need.REQUEST_KEY -> message(if (keyWaits) "links.keyWaits" else if (keyElsewhere) "links.keyElsewhere" else "feature.lacks.requestKey")
        Need.DEPENDENCIES, Need.HEADINGS, Need.THEMES, Need.CRITERIA, Need.LOAD -> message("feature.lacks.key", need.key!!)
        Need.TAKEN_ONLY -> message("feature.lacks.takenOnly")
        Need.SEVERAL_TRACKERS -> message("feature.lacks.product")
    }
}

/** Why a feature is not available, and the place of the [settings] that change it, for whoever may change them (feature-guide R3). */
internal class Reason(val text: String, val settings: String? = null)

/** The headings of the table that are no page (feature-guide R1): what a key of the profile turns on, and the commands. */
internal const val OF_THE_PROFILE = "settings-of-the-profile"
internal const val FROM_A_TERMINAL = "from-a-terminal"

/**
 * A feature of HERMES (feature-guide, "What a feature is"): what a person can do or read, and can name. Its texts are
 * `feature.<id>.name` and `feature.<id>.what` of the catalogue of the messages.
 */
internal class Feature(
    val id: String,
    /** The address of its page; empty for a command. */
    val page: String = "",
    /** The element of its page that it is; `null` for the page itself. */
    val element: String? = null,
    val needs: Set<Need> = emptySet(),
    /** The address that does what it says, as the routes write it: `POST /work-items/{number}`. */
    val action: String = "GET $page",
    /** The other addresses that serve it. */
    val others: Set<String> = emptySet(),
    /** The key of the profile that turns it on. */
    val key: String? = null,
    val command: String? = null,
    /** The version that brought it, for what came after 1.0.0. */
    val since: String? = null,
    /** Whether its page has one [element] for each tracker of a product of several (product R51). */
    val each: Boolean = false,
) {
    val name: String get() = message("feature.$id.name")

    val what: String get() = message("feature.$id.what")

    /** The heading of the table that it is under (feature-guide R1). */
    val heading: String get() = if (command != null) FROM_A_TERMINAL else if (key != null) OF_THE_PROFILE else page

    /** Where its name leads (feature-guide R2); `null` for a command. */
    val place: String? get() = if (command != null) null else page + element?.let { "#$it" }.orEmpty()

    /** The rights that it takes: that of its page, then that of what it does (roles-permissions R10). */
    val rights: List<Permission> get() = if (command != null) emptyList() else listOf("GET $page", action).mapNotNull { asked(it, ::permissionFor) }

    /** Whether a view shared by a link serves it (exports-and-sharing R11): it reads nothing of the record. */
    val shared: Boolean get() = command == null && Need.RECORD !in needs && asked(action, ::sharedOpens)
}

private fun <T> asked(address: String, answer: (HttpMethod, String) -> T): T = answer(HttpMethod.parse(address.substringBefore(' ')), address.substringAfter(' '))

private val THEMES = setOf(Need.THEMES)
private val REQUESTS = setOf(Need.REQUESTS)
private val BASE = setOf(Need.RECORD)
private val WRITES = setOf(Need.WRITES)

/** What the [key] of the profile turns on: its place is the field of the key. */
private fun setting(id: String, key: String, needs: Set<Need> = emptySet(), since: String? = null) =
    Feature(id, "/settings", fieldOf(key), needs + Need.NOT_A_DEMO, "POST /settings/profile", key = key, since = since)

/**
 * Everything HERMES can do, page by page in the order of the navigation, then the settings of the profile and the commands:
 * the one list that the table, the home page and the site show (feature-guide R1, R5, R9). `FeaturesTest` compares it with
 * the addresses, the pages, the profile and the commands (feature-guide R6).
 */
internal val FEATURES: List<Feature> = listOf(
    Feature("queues", "/to-do"),
    Feature("plan-order", "/to-do", "plan-copy", since = "1.1.0"),
    Feature("one-list", "/to-do", "plan-copy", setOf(Need.SEVERAL_TRACKERS), since = "1.3.0"),
    Feature("take-one", "/to-do", TAKEN_ANCHOR, setOf(Need.TAKEN_ONLY, Need.SEVERAL_TRACKERS), "POST $TAKEN_PAGE", since = "1.5.0"),
    Feature("team-copy", "/to-do", "copy-plan"),
    Feature("by-release", "/to-do", "by-release"),
    Feature("capacity", "/to-do", "capacity"),
    Feature("initiatives", "/to-do", "to-do-settings", action = "POST /to-do/initiatives"),
    Feature("queue-lines", "/to-do", "to-do-settings", action = "POST /to-do/limit"),

    Feature("insights", INSIGHTS_PAGE, since = "1.2.0"),
    Feature("late-releases", INSIGHTS_PAGE, needs = BASE, since = "1.4.0"),
    Feature("trends", INSIGHTS_PAGE, since = "1.5.0"),
    Feature("insight-answers", INSIGHTS_PAGE, action = "POST $INSIGHTS_PAGE/answer", since = "1.2.0"),
    Feature("insight-outcomes", INSIGHTS_PAGE, since = "1.5.0"),

    Feature("backlog", "/work-items"),
    Feature("refresh", "/work-items", "refresh", action = "POST /refresh"),
    Feature("edit-item", "/work-items", "work-items", WRITES, "POST /work-items/{number}", setOf("GET /work-items/{number}/edit")),
    Feature("bulk-edit", "/work-items", "bulk-edit", WRITES, "POST /work-items/bulk"),
    Feature("close-item", "/work-items", "work-items", WRITES, "POST /work-items/{number}", since = "1.1.0"),
    Feature("team-flow", "/work-items", "team-flow"),
    Feature("usual-stay", "/work-items", "team-flow", since = "1.5.0"),
    Feature("closing-chances", "/work-items", needs = BASE, since = "1.5.0"),
    Feature("blockers", "/work-items", "dependencies", setOf(Need.HEADINGS)),
    Feature("hygiene", "/work-items", "hygiene"),
    Feature("backlog-csv", "/work-items", "export", action = "GET /work-items.csv"),
    Feature(SIMILAR, "/work-items", "similar-work", action = "GET $SIMILAR_PAGE", others = setOf("POST $SIMILAR_PAGE"), since = "1.5.0"),

    Feature("triage", "/categorisation", needs = setOf(Need.CRITERIA)),
    Feature("categorise", "/categorisation", "to-categorise", WRITES + Need.CRITERIA, "POST /categorisation/{number}"),
    Feature("suggested-values", "/categorisation", "to-categorise", WRITES + BASE + Need.CRITERIA, "POST $SUGGESTIONS_PAGE", setOf("GET $SUGGESTIONS_PAGE"), since = "1.5.0"),

    Feature("themes", "/themes", needs = THEMES),
    Feature("theme-report", "/themes", "themes", THEMES, "GET /themes/{name}"),
    Feature("subjects", "/themes", "themes", THEMES + Need.SEVERAL_TRACKERS, "GET /product/subjects/{name}", setOf("POST /product/subjects/{name}"), since = "1.3.0"),
    Feature("theme-order", "/themes", "dependencies", THEMES + Need.HEADINGS),
    Feature("theme-edit", "/themes", "new-theme", WRITES + THEMES, "POST /themes", setOf("POST /themes/rename", "POST /themes/delete"), each = true),

    Feature("release-dates", "/milestones"),
    Feature("corrected-dates", "/milestones", "origin", setOf(Need.RECORD), each = true, since = "1.3.0"),
    Feature("roadmap", "/milestones", "roadmap", each = true),
    Feature("release-dashboard", "/milestones", "releases", action = "GET /milestones/{title}"),
    Feature("by-when", "/milestones", "releases", setOf(Need.RECORD), "GET /milestones/{title}", since = "1.4.0"),
    Feature("drift", "/milestones", "releases", setOf(Need.RECORD), "GET /milestones/{title}", since = "1.5.0"),
    Feature("what-if", "/milestones", "releases", action = "GET /milestones/{title}", since = "1.4.0"),
    Feature("release-edit", "/milestones", "new-milestone", WRITES, "POST /milestones", setOf("POST /milestones/{id}"), each = true),
    Feature("read-history", "/milestones", "read-history", setOf(Need.HISTORY), "POST /refresh/history"),

    Feature(
        "release-note", "/release-notes", action = "POST /release-notes",
        others = listOf("/release-notes/{id}", "/release-notes/{name}/{id}").flatMap { listOf("GET $it", "POST $it", "POST $it/delete", "POST $it/refresh") }.toSet(),
    ),
    Feature("release-note-pdf", "/release-notes", "drafts", action = "GET /release-notes/{id}/export.pdf", others = setOf("GET /release-notes/{name}/{id}/export.pdf")),

    Feature("links", "/links", needs = REQUESTS),
    Feature("new-link", "/links", "new-link", REQUESTS, "POST /links"),
    Feature("rate", "/links", "links", REQUESTS, "POST /links/{request}", setOf("POST /links/{request}/delete")),
    Feature("sync-requests", "/links", "sync-requests", REQUESTS + Need.REQUEST_KEY, "POST /links/sync", setOf("POST /links/{request}/sync")),
    Feature("workbook", "/links", "workbook", REQUESTS, "POST /links/import", setOf("GET /links/import", "GET /links/export.xlsx")),
    Feature("links-exports", "/links", "exports", REQUESTS, "GET /links/export.csv", setOf("GET /links/export.pdf", "GET /links/export.html")),

    Feature("sync", "/sync", action = "POST /sync", others = setOf("GET /sync/progress")),
    Feature("dry-run", "/sync", "dry-run", setOf(Need.ANY_WRITES), "POST /sync/dry-run", setOf("GET /sync/preview", "GET /sync/held"), each = true),

    Feature("history", "/history"),

    Feature("report", "/report"),
    Feature("what-moved", "/report", needs = setOf(Need.RECORD), since = "1.5.0"),

    Feature("product", "/product", "trackers", setOf(Need.SEVERAL_TRACKERS), since = "1.2.0"),
    Feature(
        "product-release", "/product", "product-releases", setOf(Need.SEVERAL_TRACKERS), "POST /product/releases",
        setOf("GET /product/releases/{id}", "POST /product/releases/{id}", "POST /product/releases/{id}/aside", "POST /product/releases/{id}/dates"), since = "1.3.0",
    ),
    Feature("past-releases", "/product", "product-releases", setOf(Need.SEVERAL_TRACKERS), since = "1.5.0"),
    Feature("product-dates", "/product", "product-releases", setOf(Need.SEVERAL_TRACKERS), since = "1.4.0"),
    Feature("same-work", "/product", "same-work", setOf(Need.SEVERAL_TRACKERS), "POST /product/same-work", setOf("GET /product/closest"), since = "1.3.0"),
    Feature("people", "/product", "people", setOf(Need.SEVERAL_TRACKERS), "POST /product/people", since = "1.3.0"),

    Feature("load", LOAD_PAGE, "load", BASE + Need.LOAD, since = "1.5.0"),

    Feature("profile", "/settings", "profile", setOf(Need.NOT_A_DEMO), "POST /settings/profile"),
    Feature("label-words", "/settings", "labels", setOf(Need.NOT_A_DEMO), "POST /settings/labels", setOf("GET /settings/labels"), since = "1.2.0"),
    Feature("add-tracker", "/settings", "trackers", setOf(Need.NOT_A_DEMO), "POST /settings/add-tracker", setOf("GET /settings/add-tracker"), since = "1.5.0"),
    Feature("tracker-parts", "/settings", "trackers", setOf(Need.NOT_A_DEMO), "POST /settings/trackers/{name}", setOf("GET /settings/trackers/{name}", "GET /settings/trackers/{name}/take-out", "POST /settings/trackers/{name}/take-out"), since = "1.2.0"),
    Feature("followed-requests", "/settings", "trackers", setOf(Need.NOT_A_DEMO), since = "1.5.0"),
    Feature("tokens", "/settings", "secrets", setOf(Need.NOT_A_DEMO), "POST /settings/secrets"),
    Feature("encryption", "/settings", "encryption", setOf(Need.NOT_A_DEMO), "POST /protect", setOf("GET /protect", "POST /settings/passphrase")),
    Feature("menu-entry", "/settings", "menu-entry", setOf(Need.NOT_A_DEMO, Need.MENU), "POST /settings/menu-entry"),

    Feature("roles", "/roles", action = "POST /roles", others = setOf("POST /roles/delete", "GET /roles/export.json")),
    Feature("share-link", "/roles", "share-link", action = "POST /roles/share", others = setOf("GET /shared/{token}")),

    Feature("record", "/learning", needs = BASE),
    Feature(
        "save-base", "/learning", "save-base", BASE + Need.NOT_A_DEMO, "POST /learning/save",
        listOf("GET /learning/restore", "POST /learning/restore").plus(listOf("file", "open", "confirm", "give-up").map { "POST /learning/restore/$it" }).toSet(),
    ),
    Feature("learning", "/learning", "switch", BASE, "POST $LEARNING_SWITCH", since = "1.4.0"),
    Feature(
        "learned-from", "/learning", "training", BASE, "POST $TRAINING_PAGE/selection", setOf("GET $TRAINING_PAGE", "POST $TRAINING_PAGE/contributions"), since = "1.4.0",
    ),
    Feature("learned-texts", "/learning", "training", BASE + Need.CRITERIA, "GET $TRAINING_PAGE", since = "1.6.0"),
    Feature("forget", "/learning", "forget", setOf(Need.NOT_A_DEMO), "POST /learning/forget"),

    setting("language", "language"),
    setting("auto-refresh", "deliveryTracker.refreshAfterHours", since = "1.1.0"),
    setting("holidays", "forecast.holidayCountry"),
    setting("flag-label", "weeklyReport.flagLabel"),
    setting("learning-sources", "learning.sources", BASE),
    setting("author-reminders", "categorisation.reminders", WRITES + Need.CRITERIA),
    setting("arbitrate-label", "priorities.arbitrateLabel", WRITES + REQUESTS),
    setting("steering-block", "priorities.steeringBlock", WRITES + REQUESTS + Need.DEPENDENCIES),
    setting("steering-section", "requestTracker.steeringSection", REQUESTS),

    Feature("demo", command = "hermes --demo"),
    Feature("network", command = "hermes --network"),
    Feature("wall-e", needs = WRITES + Need.DEPENDENCIES, command = "wall-e --profile PATH"),
)
