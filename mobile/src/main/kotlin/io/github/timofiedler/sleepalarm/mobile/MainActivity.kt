package io.github.timofiedler.sleepalarm.mobile

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import io.github.timofiedler.sleepalarm.core.NightLog
import java.io.File

class MainActivity : ComponentActivity() {
    private val repo by lazy { Repo(this) }
    private var ui by mutableStateOf(UiState())
    private val reload: () -> Unit = { Repo.IO.execute { val s = load(); runOnUiThread { ui = s } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PhoneApp(ui, change = { f -> repo.change(f) { toast(it) } }, share = ::share)
        }
    }

    override fun onResume() { super.onResume(); Repo.addListener(reload); reload(); repo.refresh() }
    override fun onPause() { Repo.removeListener(reload); super.onPause() }

    private fun load() = UiState(repo.shown, repo.watchConfig != null, repo.pending, repo.watchDeadline, repo.nights())

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun share(night: NightLog) {
        val out = File(cacheDir, "export/nacht-${night.plan.deadline}.csv").apply { parentFile!!.mkdirs() }
        repo.file(night.plan.deadline).copyTo(out, overwrite = true)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", out)
        startActivity(Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Nacht exportieren"))
    }
}
