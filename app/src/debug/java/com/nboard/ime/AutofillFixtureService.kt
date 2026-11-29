package com.nboard.ime

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.annotation.RequiresApi
import androidx.autofill.inline.v1.InlineSuggestionUi

/** Debug-only provider with fixed fake data: login, card and contact datasets, never real secrets. */
@RequiresApi(Build.VERSION_CODES.R)
class AutofillFixtureService : AutofillService() {
    private class Group(val title: String, val values: Map<String, String>)

    private val groups = listOf(
        Group("Nboard test account", mapOf(
            View.AUTOFILL_HINT_USERNAME to "nboard-test-user",
            View.AUTOFILL_HINT_PASSWORD to "test-only-secret"
        )),
        Group("Nboard test card", mapOf(
            View.AUTOFILL_HINT_CREDIT_CARD_NUMBER to "4242424242424242",
            View.AUTOFILL_HINT_CREDIT_CARD_EXPIRATION_DATE to "12/30"
        )),
        Group("Nboard test contact", mapOf(
            View.AUTOFILL_HINT_PHONE to "5550100",
            View.AUTOFILL_HINT_EMAIL_ADDRESS to "test@example.com",
            View.AUTOFILL_HINT_POSTAL_ADDRESS to "1 Test Street"
        ))
    )

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.last().structure
        val ids = HashMap<String, AutofillId>()
        fun visit(node: AssistStructure.ViewNode) {
            node.autofillHints.orEmpty().forEach { hint -> node.autofillId?.let { ids[hint] = it } }
            for (index in 0 until node.childCount) visit(node.getChildAt(index))
        }
        for (index in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(index).rootViewNode)
        val specs = request.inlineSuggestionsRequest?.inlinePresentationSpecs
        val response = FillResponse.Builder()
        var count = 0
        groups.forEach { group ->
            if (group.values.keys.none { it in ids }) return@forEach
            val spec = specs?.let { it.getOrNull(count) ?: it.lastOrNull() } ?: return@forEach
            response.addDataset(dataset(group, ids, spec))
            count++
        }
        callback.onSuccess(if (count == 0) null else response.build())
    }

    private fun dataset(group: Group, ids: Map<String, AutofillId>, spec: InlinePresentationSpec): Dataset {
        val attribution = PendingIntent.getActivity(
            this, 0, Intent(this, AutofillFixtureActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val content = InlineSuggestionUi.newContentBuilder(attribution)
            .setTitle(group.title)
            .setSubtitle("Tap to fill")
            .setContentDescription("Fill ${group.title}")
            .build()
        val menu = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, group.title)
        }
        val builder = Dataset.Builder(menu)
            .setInlinePresentation(InlinePresentation(content.slice, spec, false))
        group.values.forEach { (hint, value) ->
            ids[hint]?.let { builder.setValue(it, AutofillValue.forText(value)) }
        }
        return builder.build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onSuccess()
    }
}
