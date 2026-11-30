package t
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
class Login : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40,260,40,40) }
        l.addView(EditText(this).apply { hint = "username"; setAutofillHints(View.AUTOFILL_HINT_USERNAME); tag = "user"; contentDescription = "user"; inputType = 1 })
        l.addView(EditText(this).apply { hint = "password"; setAutofillHints(View.AUTOFILL_HINT_PASSWORD); inputType = 129 })
        setContentView(l)
    }
}
class Settings : android.app.Activity()
