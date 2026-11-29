package com.nboard.ime

internal data class HandwritingPoint(val x: Float, val y: Float, val time: Long)
internal data class HandwritingModel(val languageTag: String, val label: String)
internal data class HandwritingState(
    val models: List<HandwritingModel>,
    val selectedIndex: Int,
    val status: String,
    val busy: Boolean = false,
    val downloaded: Boolean = false,
    val hasInk: Boolean = false,
    val candidates: List<String> = emptyList(),
    val candidateVersion: Long = 0L,
    val closed: Boolean = false
)

internal interface HandwritingActions {
    val state: HandwritingState
    fun start()
    fun selectLanguage(index: Int)
    fun download()
    fun delete()
    fun inkChanged(hasStrokes: Boolean)
    fun recognize(strokes: List<List<HandwritingPoint>>)
    fun candidateAt(index: Int, version: Long): String?
    fun close()
}
