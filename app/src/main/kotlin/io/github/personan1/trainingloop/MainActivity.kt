package io.github.personan1.trainingloop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.personan1.trainingloop.ui.TrainingLoopApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TrainingLoopApplication).container
        setContent { TrainingLoopApp(container) }
    }
}
