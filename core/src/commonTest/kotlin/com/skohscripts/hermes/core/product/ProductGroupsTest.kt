package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.profile.ThemeSettings
import kotlin.test.Test
import kotlin.test.assertEquals

class ProductGroupsTest {
    private val names = listOf("app", "lib", "site")

    /** A tracker whose work items bear the [labels], one each, and what a person [said] of its labels. */
    private fun source(themes: ThemeSettings?, vararg labels: String, said: Map<String, String> = emptyMap()) =
        SubjectSource(labels.mapIndexed { index, label -> item(index + 1L, label) }, themes, said)

    private fun item(number: Long, vararg labels: String) = WorkItem(number, "Title", WorkItemState.OPEN, "", labels = labels.toList())

    private val app = ThemeSettings("theme:", ":")
    private val lib = ThemeSettings("topic/", "/")

    private fun shown(labels: List<SubjectLabel>) = labels.map { "${names[it.place]} ${it.label}${if (it.byHand) " by hand" else ""}${if (it.borne) "" else " unborne"}" }

    /** The subjects of the product, each with its labels. */
    private fun shared(vararg sources: SubjectSource) = subjectsOf(sources.toList()).filter { it.shared }.associate { it.name to shown(it.labels) }

    /** product R27: the themes of one name in two trackers are one subject, whatever their prefix, their separator, their case, their accents, their spaces and hyphens; a name that one tracker alone has, a sub-theme and a label that is no theme are none. */
    @Test
    fun joinsTheThemesOfOneName() {
        assertEquals(
            mapOf("Core:Data Base" to listOf("app theme:Core:Data Base", "lib topic/core/data-base"), "Élan" to listOf("app theme:Élan", "lib topic/elan")),
            shared(source(app, "theme:Core", "theme:Core:Data Base", "theme:Élan", "theme:C++", "bug"), source(lib, "topic/core/data-base", "topic/elan", "topic/c#", "bug"), source(null, "core")),
        )
        // The name is that of the first tracker of the profile; three trackers are one subject too, with two labels of one of them.
        assertEquals(
            mapOf("search" to listOf("app theme:search", "lib topic/SEARCH", "lib topic/Search", "site theme:search")),
            shared(source(app, "theme:search"), source(lib, "topic/Search", "topic/SEARCH"), source(app, "theme:search")),
        )
        // Twice in one tracker is no subject of the product, nor is a label without a name, or of another family.
        assertEquals(emptyMap(), shared(source(app, "theme:search", "theme:Search", "theme:", "theme:-", "theme::old"), source(app, "theme:", "theme:-", "theme::old")))
    }

    /** product R27: a person adds a theme of another name, or a label that is no theme, and takes out a theme that has the name of a subject but is another thing; a label has one subject at most, and what was said of a label that no work item bears stays. */
    @Test
    fun keepsWhatAPersonSays() {
        val sources = { said: Map<String, String>, plain: Map<String, String> ->
            arrayOf(source(app, "theme:search", "theme:docs"), source(lib, "topic/find", "topic/docs", said = said), source(null, "area-search", "bug", said = plain))
        }
        assertEquals(
            mapOf("docs" to listOf("app theme:docs", "lib topic/docs"), "search" to listOf("app theme:search", "lib topic/find by hand", "site area-search by hand")),
            shared(*sources(mapOf("topic/find" to "Search"), mapOf("area-search" to "search"))),
        )
        // Taken out: the two others would stay joined, here one is left, which is no subject any more, though its page still says what is out.
        val out = subjectsOf(sources(mapOf("topic/docs" to ""), emptyMap()).toList())
        assertEquals(emptyList(), out.filter { it.shared })
        assertEquals(listOf("app theme:docs") to listOf("lib topic/docs"), out.single { it.key == "docs" }.let { shown(it.labels) to shown(it.out) })
        // Given to another subject, it leaves that of its name.
        val moved = subjectsOf(sources(mapOf("topic/docs" to "search"), emptyMap()).toList())
        assertEquals(listOf("app theme:search", "lib topic/docs by hand"), shown(moved.single { it.key == "search" }.labels))
        assertEquals(listOf("lib topic/docs by hand"), shown(moved.single { it.key == "docs" }.out))
        // Said of a label that is gone: it stays, and the subject with it, as long as a work item bears another of its labels.
        assertEquals(mapOf("search" to listOf("app theme:search", "lib topic/lost by hand unborne")), shared(source(app, "theme:search"), source(lib, "topic/x", said = mapOf("topic/lost" to "search"))))
        assertEquals(emptyMap(), shared(source(app, "theme:x"), source(lib, "topic/y", said = mapOf("topic/lost" to "search"))))
        // Without a theme of that name, the subject is written as it was when the label was added.
        assertEquals(listOf("Look up"), subjectsOf(listOf(source(app, "theme:x"), source(null, "find", said = mapOf("find" to "Look up")))).filter { it.shared }.map { it.name })
    }

    /** product R45: an initiative on a subject covers the work items that bear one of its labels, or a theme below one of its themes, but not what a person took out. */
    @Test
    fun tellsTheSubjectsOfAWorkItem() {
        val said = mapOf("topic/find" to "search", "topic/docs" to "", "bug" to "Defects")
        val source = source(lib, said = said)
        fun of(vararg labels: String) = subjectsBorne(source, item(1, *labels))
        assertEquals(listOf("search"), of("topic/find", "topic/Search"))
        assertEquals(listOf("search", "search:index"), of("topic/search/index").sorted())
        assertEquals(listOf("find:index", "search"), of("topic/find/index").sorted())
        assertEquals(listOf("docs:api"), of("topic/docs", "topic/docs/api"))
        assertEquals(listOf("defects"), of("bug", "other", "topic/"))
        assertEquals(emptyList(), subjectsBorne(source(null), item(1, "topic/find")))
    }

    /** product R65: what a person said follows a label that HERMES renames; that a theme is not the subject of its old name is forgotten; and what was added to a subject follows its last theme to its new name, but stays when another tracker still has the old name. */
    @Test
    fun followsTheLabelsRenamed() {
        val find = mapOf("topic/find" to "search")
        // The label added by hand is renamed: it stays in its subject, and needs nothing said once it has its name.
        val byHand = listOf(source(app, "theme:search"), source(lib, "topic/find", said = find))
        assertEquals(mapOf(1 to mapOf("topic/find" to null, "topic/lookup" to "search")), afterRename(byHand, 1, mapOf("topic/find" to "topic/lookup")))
        assertEquals(mapOf(1 to mapOf("topic/find" to null)), afterRename(byHand, 1, mapOf("topic/find" to "topic/Search")))
        // The last theme of the name is renamed: the label added follows it, and needs nothing said when this is its own name.
        assertEquals(mapOf(1 to mapOf("topic/find" to "Look:up")), afterRename(byHand, 0, mapOf("theme:search" to "theme:Look:up")))
        assertEquals(mapOf(1 to mapOf("topic/find" to null)), afterRename(byHand, 0, mapOf("theme:search" to "theme:find")))
        assertEquals(emptyMap(), afterRename(byHand, 0, mapOf("theme:search" to "theme:Search")))
        // Another tracker keeps the old name: the subject stays there. One taken out of it does not hold it.
        assertEquals(emptyMap(), afterRename(byHand + source(app, "theme:search"), 0, mapOf("theme:search" to "theme:lookup")))
        assertEquals(mapOf(1 to mapOf("topic/find" to "lookup")), afterRename(byHand + source(app, "theme:search", said = mapOf("theme:search" to "")), 0, mapOf("theme:search" to "theme:lookup")))
        // Not the subject of its old name: the new one says something else, and the subject it was not in stays as it is.
        val out = listOf(source(app, "theme:docs", said = mapOf("theme:docs" to "")), source(lib, "topic/find", said = mapOf("topic/find" to "docs")))
        assertEquals(mapOf(0 to mapOf("theme:docs" to null)), afterRename(out, 0, mapOf("theme:docs" to "theme:manual")))
        assertEquals(mapOf(0 to mapOf("theme:docs" to null, "theme:Docs" to "")), afterRename(out, 0, mapOf("theme:docs" to "theme:Docs")))
        // A label that nothing was said of, and that no subject rests on, changes nothing.
        assertEquals(emptyMap(), afterRename(byHand, 0, mapOf("theme:other" to "theme:one")))
    }
}
