package com.nboard.ime

import java.io.File

/** Pure feature reducers describe effects; only the composition boundary executes them. */
internal data class FeatureTransition<S, E>(
    val state: S,
    val effects: List<E> = emptyList()
)

/** Bounded editor context, captured on explicit user action and checked again before insertion. */
internal data class FeatureEditorSnapshot(
    val sessionId: Long,
    val before: String,
    val selected: String,
    val after: String,
    val selectionStart: Int = -1,
    val selectionEnd: Int = -1
)

internal data class FeatureMedia(val file: File, val mimeType: String)

/** Function-valued ports keep feature behavior independent of Android and presentation. */
internal data class FeatureEditorPorts(
    val capture: () -> FeatureEditorSnapshot?,
    val insertText: (FeatureEditorSnapshot, String) -> Boolean,
    val insertMedia: (FeatureEditorSnapshot, FeatureMedia) -> Boolean,
    val pickImage: suspend () -> FeatureMedia?,
    val readClipboard: () -> String?
)
