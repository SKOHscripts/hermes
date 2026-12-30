package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.roles.Permission
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.html.ButtonType
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.dd
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.p
import kotlinx.html.span
import java.lang.module.ModuleDescriptor.Version
import java.text.Normalizer

/** The address of the table of the features (feature-guide R1). */
internal const val FEATURES_PAGE = "/features"

/** The version of the features that have none (feature-guide R7). */
private const val FIRST_VERSION = "1.0.0"

private val NUMBERS = Regex("""\d+(\.\d+)*""")

/** The version that [text] writes, to compare as numbers: 1.10.0 comes after 1.9.0; `null` when it writes none. */
internal fun version(text: String?): Version? = text?.takeIf(NUMBERS::matches)?.let(Version::parse)

private val MARKS = Regex("""\p{M}+""")

/** [text] as the search compares it (feature-guide R4): without case nor accent, with plain spaces and apostrophes. */
private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKD).replace(MARKS, "").replace('’', '\'').lowercase()

/** The place of the panel of a [heading] of the table, which the home page leads to (feature-guide R5). */
internal fun headingAnchor(heading: String): String = heading.removePrefix("/")

/**
 * The page "Features" (feature-guide R1 to R4, R8): everything HERMES can do, under the name of its page, with a link to its
 * place or the reason why it is not available to who asks, as the installation stands [here]. `q` searches it, and
 * `since` keeps what a version and the later ones brought. The guided tour starts and ends there (R10, R14), and the tips are turned
 * off and on there (R20).
 */
internal fun Application.featuresPage(notice: Notice? = null, tips: Tips? = null, here: suspend (ApplicationCall) -> Here) {
    routing {
        get(FEATURES_PAGE) {
            val viewer = call.viewer
            val installation = here(call)
            val said = notice?.take()
            // A shared view has no guide (feature-guide R21).
            val tipsOn = tips?.takeIf { viewer?.shared != true }?.on(viewer)
            val asked = call.request.queryParameters["q"].orEmpty().trim()
            val words = plain(asked).split(' ').filter { it.isNotEmpty() }
            val since = version(call.request.queryParameters["since"])
            val listed = installation.listed(FEATURES)
            val versions = listed.mapNotNull { it.since }.distinct().sortedByDescending(::version)
            val shown = listed.filter { feature ->
                val texts = plain("${feature.name} ${feature.what}")
                words.all { it in texts } && (since == null || version(feature.since ?: FIRST_VERSION)!! >= since)
            }
            call.respondHtml {
                pageHead(message("features.pageTitle"))
                page(FEATURES_PAGE, viewer) {
                    val first = stepsFor(installation, viewer).firstOrNull()
                    pageTitle(message("features.heading"), { +message("features.intro") }, actions = {
                        first?.let { takeTheTour(it) }
                        demoButton(installation, viewer, FEATURES_PAGE)
                        tipsOn?.let { tipsSwitch(it) }
                    })
                    lastNotice(said)
                    // The card of the tour says it already (R13).
                    if (viewer?.tour == null) whatFillsThePages(installation, viewer)
                    form(action = FEATURES_PAGE, method = FormMethod.get, classes = "filters") {
                        span("filters-send") {
                            input(InputType.search, name = "q") {
                                value = asked
                                placeholder = message("features.search")
                                attributes["aria-label"] = message("features.search")
                            }
                            button(type = ButtonType.submit) { +message("filter.submit") }
                        }
                        for (version in versions) a(href = "$FEATURES_PAGE?since=$version") { +message("features.newSince", version) }
                        if (shown.size < listed.size) a(href = FEATURES_PAGE) { +message("features.all") }
                    }
                    if (shown.isEmpty()) empty(message("features.none"))
                    for ((heading, features) in shown.groupBy { it.heading }) {
                        fold(headingAnchor(heading), message(PAGE_NAMES[heading] ?: "features.$heading"), message("features.count", features.size), open = words.isNotEmpty() || since != null) {
                            dl("card features") { for (feature in features) line(feature, installation.placeOf(feature), installation.refuses(feature, viewer), installation.notFor(feature)) }
                        }
                    }
                }
            }
        }
    }
}

/** The line of a [feature] (feature-guide R1 to R3): its name, a link to its [place] unless a [reason] keeps it away, the version that brought it, then what it serves, and the trackers it is [notFor] (product R51). */
private fun DL.line(feature: Feature, place: String?, reason: Reason?, notFor: List<String>) {
    val lines = this
    div {
        lines.dt {
            if (reason != null) span(SECONDARY) { +feature.name } else if (place != null) a(href = place) { +feature.name } else +feature.name
            feature.since?.let {
                +" "
                chip(message("features.version", it))
            }
        }
        lines.dd {
            +feature.what
            (feature.command ?: feature.key)?.let { under { code { +it } } }
            if (reason != null) under { because(reason) } else for (others in notFor) under { +others }
        }
    }
}

/** Why a feature is not available (feature-guide R3), with a link to what changes it for whoever may. */
internal fun FlowOrPhrasingContent.because(reason: Reason) {
    +reason.text
    reason.settings?.let {
        +" · "
        a(href = it) { +message("nav.settings") }
    }
}

/**
 * What fills the pages, while nothing does (feature-guide R8): the token, for whoever may give one (skeleton R8), then the
 * button of the first refresh, for whoever may press it, unless HERMES is reading by itself (storage R28). A tracker without a token
 * is named while the others are read (product R51), and a token that was given for another address says which (settings R17).
 */
internal fun FlowContent.whatFillsThePages(here: Here, viewer: Viewer?) {
    fun may(right: Permission) = viewer == null || (!viewer.shared && right in viewer.permissions)
    val (text, place) = when {
        here.elsewhere.isNotEmpty() && may(Permission.OWN_SETTINGS) ->
            (here.elsewhere + listOfNotNull(message("home.noToken.several", here.withoutToken.joinToString(", ")).takeIf { here.withoutToken.isNotEmpty() })).joinToString(" ") to "/settings#secrets"
        here.withoutToken.isNotEmpty() && may(Permission.OWN_SETTINGS) -> message("home.noToken.several", here.withoutToken.joinToString(", ")) to "/settings"
        here.noToken -> if (may(Permission.OWN_SETTINGS)) message(if (here.tokenWaits) "home.tokenWaits" else "home.noToken") to "/settings" else return
        here.neverRead && may(Permission.DELIVERY_READ) && viewer?.reading?.invoke(null) != true -> message("features.neverRead") to "/work-items#refresh"
        else -> return
    }
    p {
        +text
        +" "
        a(href = place) { +message(PAGE_NAMES.getValue(place.substringBefore('#'))) }
    }
}
