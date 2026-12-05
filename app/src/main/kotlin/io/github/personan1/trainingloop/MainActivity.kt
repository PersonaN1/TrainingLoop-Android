package io.github.personan1.trainingloop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.personan1.trainingloop.data.DebugSeeds
import io.github.personan1.trainingloop.ui.TrainingLoopApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TrainingLoopApplication).container
        // Debug builds: sample data from the launch intent's extras (no-op in release). Not again after recreation.
        if (savedInstanceState == null) DebugSeeds.apply(container, intent)
        setContent { TrainingLoopApp(container) }
    }
}
