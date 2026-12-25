package id.zen.zenread.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

// Palet ZenRead: teal gelap + aksen amber, selaras ikon launcher.
val ZenBackground = Color(0xFF0B2B33)
val ZenSurface = Color(0xFF10404C)
val ZenSurfaceVariant = Color(0xFF164E5E)
val ZenAmber = Color(0xFFF5B544)
val ZenOnBackground = Color(0xFFF2F7F8)
val ZenMuted = Color(0xFFA9C3C9)

private val ZenColorScheme = darkColorScheme(
    primary = ZenAmber,
    onPrimary = Color(0xFF2B1D02),
    secondary = Color(0xFF9BE3F5),
    background = ZenBackground,
    onBackground = ZenOnBackground,
    surface = ZenSurface,
    onSurface = ZenOnBackground,
    surfaceVariant = ZenSurfaceVariant,
    onSurfaceVariant = ZenMuted,
    outline = Color(0xFF2A6274),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ZenReadTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    ZenReadApp()
                }
            }
        }
    }
}

@Composable
fun ZenReadTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZenColorScheme,
        content = content,
    )
}
