package com.sonara.app.player


fun indexAfterInsert(currentIndex: Int, insertAt: Int): Int =
    if (currentIndex >= 0 && insertAt <= currentIndex) currentIndex + 1 else currentIndex

fun indexAfterRemove(currentIndex: Int, removedIndex: Int): Int =
    if (removedIndex < currentIndex) currentIndex - 1 else currentIndex

fun nextPlayableIndex(size: Int, fromIndex: Int, isDisliked: (Int) -> Boolean): Int {
    var i = fromIndex + 1
    while (i < size) {
        if (!isDisliked(i)) return i
        i++
    }
    return -1
}
