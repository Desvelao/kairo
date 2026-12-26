package app.event_scope.debug

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Debug-only stand-in for an automation app: `am start -n <id>/app.event_scope.debug.DebugCallerActivity --es type coffee --es field.amount 2`
 * forwards its string extras to the Intent API of this app as a LOG request and shows the reply on screen.
 */
class DebugCallerActivity : AppCompatActivity() {
    private val view by lazy { TextView(this).apply { setPadding(48, 96, 48, 48); textSize = 16f } }

    @Deprecated("Deprecated in Java")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(view)
        view.text = "waiting for the reply…"
        val action = intent.getStringExtra("do") ?: "LOG"
        val out = Intent("$packageName.action.$action")
        intent.extras?.keySet()?.filter { it != "do" }?.forEach { out.putExtra(it, intent.getStringExtra(it)) }
        startActivityForResult(out, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        view.text = "result=$resultCode status=${data?.getStringExtra("status")} record_id=${data?.getStringExtra("record_id")} error=${data?.getStringExtra("error")}"
    }
}
