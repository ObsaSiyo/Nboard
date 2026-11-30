package t
import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.*
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.util.Log
import androidx.autofill.inline.v1.InlineSuggestionUi
class Svc : AutofillService() {
    override fun onFillRequest(req: FillRequest, c: CancellationSignal, cb: FillCallback) {
        val ids = ArrayList<Pair<AutofillId, String?>>()
        fun walk(n: AssistStructure.ViewNode) {
            val hint = n.autofillHints?.firstOrNull()
            if (n.autofillId != null && hint != null) ids.add(n.autofillId!! to hint)
            for (i in 0 until n.childCount) walk(n.getChildAt(i))
        }
        val s = req.fillContexts.last().structure
        for (i in 0 until s.windowNodeCount) walk(s.getWindowNodeAt(i).rootViewNode)
        Log.i("AFSVC", "fill request ids=${ids.size} inline=${req.inlineSuggestionsRequest != null}")
        if (ids.isEmpty()) { cb.onSuccess(null); return }
        val user = ids.firstOrNull { it.second == "username" }?.first
        val pass = ids.firstOrNull { it.second == "password" }?.first
        val inl = req.inlineSuggestionsRequest
        val resp = FillResponse.Builder()
        for ((i, who) in listOf("alice@example.com", "bob@example.com", "carol@example.com").withIndex()) {
            val rv = RemoteViews(packageName, android.R.layout.simple_list_item_1).apply { setTextViewText(android.R.id.text1, who) }
            val d = Dataset.Builder(rv)
            if (user != null) d.setValue(user, AutofillValue.forText(who), rv)
            if (pass != null) d.setValue(pass, AutofillValue.forText("hunter2-$i"), rv)
            if (inl != null) {
                val specs = inl.inlinePresentationSpecs
                val spec = specs[minOf(i, specs.size - 1)]
                val pi = PendingIntent.getActivity(this, 0, Intent(this, Settings::class.java), PendingIntent.FLAG_IMMUTABLE)
                val slice = InlineSuggestionUi.newContentBuilder(pi).setTitle(who).setSubtitle("afsvc").build().slice
                d.setInlinePresentation(InlinePresentation(slice, spec, false))
            }
            resp.addDataset(d.build())
        }
        cb.onSuccess(resp.build())
    }
    override fun onSaveRequest(r: SaveRequest, cb: SaveCallback) { cb.onSuccess() }
}
