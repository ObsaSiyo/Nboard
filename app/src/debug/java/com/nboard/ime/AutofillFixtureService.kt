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
import androidx.annotation.RequiresApi
import androidx.autofill.inline.v1.InlineSuggestionUi

@RequiresApi(Build.VERSION_CODES.R)
class AutofillFixtureService : AutofillService() {
    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.last().structure
        var username: AutofillId? = null
        var password: AutofillId? = null
        fun visit(node: AssistStructure.ViewNode) {
            val hints = node.autofillHints.orEmpty()
            if (View.AUTOFILL_HINT_USERNAME in hints) username = node.autofillId
            if (View.AUTOFILL_HINT_PASSWORD in hints) password = node.autofillId
            for (index in 0 until node.childCount) visit(node.getChildAt(index))
        }
        for (index in 0 until structure.windowNodeCount) visit(structure.getWindowNodeAt(index).rootViewNode)
        val userId = username
        val passwordId = password
        val spec = request.inlineSuggestionsRequest?.inlinePresentationSpecs?.firstOrNull()
        if (userId == null || passwordId == null || spec == null) {
            callback.onSuccess(null)
            return
        }
        val attribution = PendingIntent.getActivity(
            this, 0, Intent(this, AutofillFixtureActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val content = InlineSuggestionUi.newContentBuilder(attribution)
            .setTitle("Nboard test account")
            .setSubtitle("Tap to fill")
            .setContentDescription("Fill Nboard test account")
            .build()
        val menu = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "Nboard test account")
        }
        val dataset = Dataset.Builder(menu)
            .setInlinePresentation(InlinePresentation(content.slice, spec, false))
            .setValue(userId, AutofillValue.forText("nboard-test-user"))
            .setValue(passwordId, AutofillValue.forText("test-only-secret"))
            .build()
        callback.onSuccess(FillResponse.Builder().addDataset(dataset).build())
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        callback.onSuccess()
    }
}
