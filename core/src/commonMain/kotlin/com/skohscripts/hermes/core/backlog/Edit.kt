package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.profile.DependencySettings
import com.skohscripts.hermes.core.profile.ThemeSettings

/** What the edit form of a work item says (backlog R9); `null` and empty leave that part alone. */
data class ItemEdit(
    val state: String? = null,
    val priority: String? = null,
    /** A title. */
    val milestone: String? = null,
    /** Only the change of several items removes a milestone (backlog R12). */
    val removeMilestone: Boolean = false,
    /** The ID of a member. */
    val assigneeId: Long? = null,
    val addLabels: List<String> = emptyList(),
    val removeLabels: List<String> = emptyList(),
    /** The ticked themes, without the prefix; `null` when the form does not show the themes. */
    val themes: List<String>? = null,
    val newThemes: String = "",
)

/** Labels to add and to remove, each sorted. */
data class LabelChanges(val add: List<String>, val remove: List<String>)

private fun ThemeSettings.isTheme(label: String) = label.startsWith(prefix) && !label.substring(prefix.length).startsWith(separator)

/** A theme and its ancestors, as labels: "a:b" gives "theme:a" and "theme:a:b". */
private fun ThemeSettings.withAncestors(name: String): List<String> {
    val parts = name.split(separator).map(String::trim).filter(String::isNotEmpty)
    return parts.indices.map { prefix + parts.take(it + 1).joinToString(separator) }
}

/**
 * The theme labels to add and to remove so that an item that carries [labels] has the [checked] themes and those of
 * the [free] text, with their ancestors, and no other theme (backlog R9, BKL-28).
 */
fun themeChanges(labels: List<String>, checked: List<String>, free: String, themes: ThemeSettings): LabelChanges {
    val names = checked + free.split(',', ';').map { it.trim().removePrefix(themes.prefix) }
    // The parts are split on the separator, so a doubled separator is read as one.
    val wanted = names.flatMap(themes::withAncestors).toSet()
    val current = labels.filter(themes::isTheme).toSet()
    return LabelChanges((wanted - current).sorted(), (current - wanted).sorted())
}

/** The change that [edit] asks of [item], read through the profile and the cached [milestones] (backlog R9). */
fun planEdit(item: WorkItem, edit: ItemEdit, dependencies: DependencySettings?, milestones: List<Milestone>): WorkItemChange {
    val themes = dependencies?.themes
    val add = edit.addLabels.map(String::trim).filter(String::isNotEmpty).toMutableList()
    val remove = edit.removeLabels.map(String::trim).filter(String::isNotEmpty).toMutableList()
    if (themes != null) {
        if (edit.themes != null) {
            val changes = themeChanges(item.labels, edit.themes, edit.newThemes, themes)
            add += changes.add
            remove += changes.remove
        }
        add += add.filter(themes::isTheme).flatMap { themes.withAncestors(it.substring(themes.prefix.length)) }
    }
    // The value chosen in one of the profile's lists replaces the item's other values of that list.
    fun replace(chosen: String?, values: List<String>?) {
        val value = values?.firstOrNull { it.equals(chosen?.trim(), ignoreCase = true) } ?: return
        add += value
        remove += item.labels.filter { label -> values.any { it.equals(label.trim(), ignoreCase = true) } }
    }
    replace(edit.state, dependencies?.workflowStates)
    replace(edit.priority, dependencies?.priorityScale)
    val has = item.labels.map { it.lowercase() }.toSet()
    val added = add.distinct().filter { it.lowercase() !in has }
    val kept = add.map { it.lowercase() }.toSet()
    return WorkItemChange(
        addLabels = added,
        removeLabels = remove.distinct().filter { it.lowercase() !in kept && it in item.labels },
        // 0 removes the milestone (providers R10).
        milestoneId = if (edit.removeMilestone) 0L.takeIf { !item.milestone.isNullOrEmpty() } else milestones.firstOrNull { it.title == edit.milestone }?.id?.takeIf { edit.milestone != item.milestone },
        assigneeIds = edit.assigneeId?.let(::listOf),
    )
}

/** Whether a change asks nothing of the tracker. */
fun WorkItemChange.isEmpty(): Boolean = description == null && addLabels.isEmpty() && removeLabels.isEmpty() && milestoneId == null && assigneeIds == null
