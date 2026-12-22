package ca.traintimes.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ca.traintimes.app.ui.PlaceholderScreen
import ca.traintimes.app.ui.TrainTimesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TrainTimesTheme {
                PlaceholderScreen()
            }
        }
    }
}
