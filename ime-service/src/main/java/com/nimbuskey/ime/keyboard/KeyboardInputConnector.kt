package com.nimbuskey.ime.keyboard

/**
 * Narrow abstraction over Android's `InputConnection`.
 */
interface KeyboardInputConnector {

    /** Commits literal text at the current cursor position. */
    fun commitText(text: String)

    /** Deletes exactly one character immediately before the cursor. */
    fun deleteCharacterBeforeCursor()

    /** Deletes [count] characters immediately before the cursor. */
    fun deleteCharactersBeforeCursor(count: Int)

    /** Inserts a newline, or triggers the active field's declared editor action. */
    fun commitEnter()

    /** Moves the cursor in the given direction. */
    fun moveCursor(direction: CursorDirection)

    /** Text editing actions. */
    fun selectAll()
    fun copy()
    fun cut()
    fun paste()
    fun undo()
    fun redo()
    
    /** Start voice input recognition. */
    fun startVoiceInput()

    /** Gets text around the cursor. Returns (before, after). */
    fun getSurroundingText(before: Int, after: Int): Pair<String, String>

    /** Deletes surrounding text. */
    fun deleteSurroundingText(before: Int, after: Int)
}
