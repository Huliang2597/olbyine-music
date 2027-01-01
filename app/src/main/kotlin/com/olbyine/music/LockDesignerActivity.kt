package com.olbyine.music

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.olbyine.music.ui.LockDesign
import com.olbyine.music.ui.LockDesignStore
import com.olbyine.music.ui.LockDesigner
import com.olbyine.music.ui.StyleHost
import com.olbyine.music.ui.IosBlue
import com.olbyine.music.ui.boostFrames
import com.olbyine.music.ui.iosLook
import com.olbyine.music.ui.requestHighRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 锁屏设计器：全屏编辑一个自定义锁屏设计。 */
class LockDesignerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        window.decorView.post { requestHighRefresh() }
        boostFrames()
        val id = intent.getStringExtra(EXTRA_ID)
        val template = intent.getStringExtra(EXTRA_TEMPLATE)
        val purpose = intent.getStringExtra(EXTRA_PURPOSE) ?: com.olbyine.music.ui.PURPOSE_LOCK
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF7C9CFF))) {
                val design by produceState<LockDesign?>(null) {
                    value = withContext(Dispatchers.IO) {
                        id?.let { LockDesignStore.load(this@LockDesignerActivity, it) }
                            ?: LockDesignStore.template(template, purpose)
                    }
                }
                val settings by (application as OlbyineApplication).settings.settings.collectAsState()
                design?.let {
                    StyleHost(settings) {
                        val colors = MaterialTheme.colorScheme
                        MaterialTheme(
                            colorScheme = if (iosLook()) colors.copy(primary = IosBlue, onPrimary = androidx.compose.ui.graphics.Color.White) else colors,
                            shapes = MaterialTheme.shapes,
                            typography = MaterialTheme.typography,
                        ) { LockDesigner(it, onClose = ::finish) }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "design_id"
        private const val EXTRA_TEMPLATE = "template"
        private const val EXTRA_PURPOSE = "purpose"

        fun open(context: Context, id: String? = null, template: String? = null, purpose: String = com.olbyine.music.ui.PURPOSE_LOCK) {
            context.startActivity(
                Intent(context, LockDesignerActivity::class.java)
                    .putExtra(EXTRA_ID, id)
                    .putExtra(EXTRA_TEMPLATE, template)
                    .putExtra(EXTRA_PURPOSE, purpose)
                    .addFlags(if (context is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
