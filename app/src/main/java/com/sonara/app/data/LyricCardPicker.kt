package com.sonara.app.data


const val MAX_PICKER_LINES = 5

data class PickerRow(
    val index: Int,
    val text: String,
    val timeMs: Long,
)

fun pickerRows(
    kind: LyricsApi.Kind,
    lines: List<LyricsApi.Line>,
): List<PickerRow> = lines.mapIndexedNotNull { index, line ->
    val text = line.text
    if (text.isBlank()) null
    else PickerRow(
        index = index,
        text = text,
        timeMs = if (kind == LyricsApi.Kind.SYNCED) line.timeMs else 0L,
    )
}

fun defaultPickerSelection(
    kind: LyricsApi.Kind,
    lines: List<LyricsApi.Line>,
    activeIndex: Int,
): Set<Int> = selectLyricCardIndices(kind, lines, activeIndex).toSet()

data class ToggleResult(
    val selected: Set<Int>,
    val accepted: Boolean,
)

fun togglePickerSelection(
    selected: Set<Int>,
    index: Int,
    max: Int = MAX_PICKER_LINES,
): ToggleResult {
    return if (index in selected) {
        ToggleResult(selected - index, true)
    } else if (selected.size >= max) {
        ToggleResult(selected, false)
    } else {
        ToggleResult(selected + index, true)
    }
}

fun orderedPickerSelection(selected: Set<Int>): List<Int> = selected.sorted()

fun canSharePickerSelection(selected: Set<Int>): Boolean = selected.isNotEmpty()

fun resolveAccentPosition(
    chosenOrdered: List<Int>,
    activeIndex: Int,
): Int = chosenOrdered.indexOf(activeIndex)
