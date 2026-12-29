package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.profile.ThemeSettings

/** What separates the levels of the name of a subject, whatever separates those of a theme in each tracker (product R27). */
private const val LEVELS = ":"

/**
 * What the subjects read of a tracker (product R27): its cached work [items], its [themes], `null` when its profile names none, and what a
 * person [said] of its labels: the name of the subject that each one is in, empty when it is not in that of its own name.
 */
class SubjectSource(val items: Collection<WorkItem>, val themes: ThemeSettings?, val said: Map<String, String> = emptyMap()) {
    /** The name that [label] gives by itself to a subject; `null` when it is no theme. */
    fun nameOf(label: String): String? {
        val (prefix, separator) = themes ?: return null
        val theme = label.takeIf { it.startsWith(prefix) }?.substring(prefix.length)
        return theme?.takeIf { !it.startsWith(separator) }?.replace(separator, LEVELS)?.takeIf { compared(it).isNotEmpty() }
    }

    /** What the name of [label] is compared by. */
    internal fun keyOf(label: String): String? = nameOf(label)?.let(::compared)

    /** The name of the subject that [label] is in, `null` for none: what a person said, otherwise its own. */
    fun subjectOf(label: String): String? = if (label in said) said.getValue(label).ifEmpty { null } else nameOf(label)

    /** Whether [label] is in the subject [name]. */
    fun isIn(label: String, name: String): Boolean = subjectOf(label)?.let(::compared) == compared(name)

    /** What to keep of [label] once a person says whether it [belongs] to the subject [name] (product R65): that name, empty for none, `null` when what the label says by itself is enough. */
    fun saying(label: String, name: String, belongs: Boolean): String? = if (compared(name) == keyOf(label)) "".takeIf { !belongs } else name.takeIf { belongs }
}

/** A label of a subject (product R64): that of the tracker at [place], which a person added when it is [byHand], and which a cached work item bears when it is [borne]. */
data class SubjectLabel(val place: Int, val label: String, val byHand: Boolean, val borne: Boolean)

/** A subject (product R27): its [name] as it is written, its [labels], tracker after tracker, and the themes of its name that a person put [out] of it. */
data class Subject(val name: String, val labels: List<SubjectLabel>, val out: List<SubjectLabel>) {
    /** What identifies it: its name as names are compared. */
    val key: String = compared(name)

    /** Whether it is one of the product, and not the theme of a tracker: work items of two trackers bear its labels, or a person added one. */
    val shared: Boolean = labels.filter { it.borne }.let { borne -> borne.isNotEmpty() && (labels.any { it.byHand } || borne.any { it.place != borne.first().place }) }
}

/** The names that the labels of the [sources] have, by key: those that several trackers share, which are [Subject.shared], and those of one alone (product R27). */
fun subjectsOf(sources: List<SubjectSource>): List<Subject> {
    val labels = sources.flatMapIndexed { place, source ->
        val borne = source.items.flatMapTo(mutableSetOf()) { it.labels }
        (borne + source.said.keys).sorted().map { label ->
            SubjectLabel(place, label, source.said[label].orEmpty().let { it.isNotEmpty() && compared(it) != source.keyOf(label) }, label in borne)
        }
    }
    fun byKey(name: (SubjectLabel) -> String?) = labels.mapNotNull { label -> name(label)?.let { it to label } }.groupBy({ compared(it.first) }, { it })
    val named = byKey { sources[it.place].nameOf(it.label) }
    val members = byKey { sources[it.place].subjectOf(it.label) }
    return (named.keys + members.keys).sorted().map { key ->
        val own = members[key].orEmpty()
        // As the first tracker writes it, otherwise as a person did.
        val name = own.firstOrNull { !it.second.byHand } ?: named[key]?.first() ?: own.first()
        Subject(name.first, own.map { it.second }, named[key].orEmpty().map { it.second } - own.map { it.second }.toSet())
    }
}

/** The keys of the subjects that [item] takes part in for an initiative (product R45): those of its labels, and of the themes above its own (work-queues R14). */
fun subjectsBorne(source: SubjectSource, item: WorkItem): List<String> = item.labels.flatMap { label ->
    val separator = source.themes?.separator
    if (separator == null || source.nameOf(label) == null) return@flatMap listOf(label)
    val prefix = source.themes.prefix
    val levels = label.substring(prefix.length).split(separator)
    levels.indices.map { prefix + levels.take(it + 1).joinToString(separator) }
}.mapNotNull(source::subjectOf).map(::compared).distinct()

/**
 * What changes of what a person said once the labels of the tracker at [place] are [renamed], from the old one to the new (product R65):
 * by place, the subject of each label, `null` to forget it. What is said of a label follows it, but that it is not the subject of its
 * old name; and what was added to a subject whose last theme is renamed follows it to its new name.
 */
fun afterRename(sources: List<SubjectSource>, place: Int, renamed: Map<String, String>): Map<Int, Map<String, String?>> {
    val at = sources[place]
    /** Whether a theme that is not renamed is in the subject of its name, [key]. */
    fun held(key: String) = sources.withIndex().any { (index, source) ->
        source.items.any { item -> item.labels.any { it !in source.said && !(index == place && it in renamed) && source.keyOf(it) == key } }
    }
    val moved = renamed.mapNotNull { (old, new) ->
        val key = at.keyOf(old)?.takeIf { old !in at.said && it != at.keyOf(new) && !held(it) } ?: return@mapNotNull null
        at.nameOf(new)?.let { key to it }
    }.toMap()
    return sources.withIndex().associate { (index, source) ->
        val now = source.said.mapNotNull { (old, subject) ->
            val label = renamed[old].takeIf { index == place } ?: old
            val said = moved[compared(subject)] ?: subject
            (label to said).takeIf { if (said.isEmpty()) source.keyOf(label) == source.keyOf(old) else compared(said) != source.keyOf(label) }
        }.toMap()
        index to (source.said.keys - now.keys).associateWith { null } + now.filter { (label, subject) -> source.said[label] != subject }
    }.filterValues { it.isNotEmpty() }
}
