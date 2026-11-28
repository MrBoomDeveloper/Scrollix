package com.mrboomdev.scrollix.ui.components.photoeditor

/**
 * Editor sessions outlive the editor dialog, so closing the editor without
 * applying keeps the undo history of that pending photo. A session is dropped
 * once the edit is applied (the attachment is replaced by the baked file) and
 * the registry keeps only the most recent sessions.
 */
internal object PhotoEditorSessions {
    private const val MaxSessions = 8

    private val sessions = mutableMapOf<String, EditorSession>()

    fun sessionFor(path: String): EditorSession = sessions.getOrPut(path) {
        if (sessions.size >= MaxSessions) {
            sessions.remove(sessions.keys.first())
        }

        EditorSession()
    }

    fun forget(path: String) {
        sessions.remove(path)
    }
}
