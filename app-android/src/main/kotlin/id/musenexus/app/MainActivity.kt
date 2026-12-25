package id.musenexus.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import id.musenexus.app.ui.Batch0HomeScreen
import id.musenexus.app.ui.theme.MuseNexusTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MuseNexusTheme {
                Batch0HomeScreen()
            }
        }
    }
}
