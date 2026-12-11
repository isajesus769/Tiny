package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.TinyApp
import com.example.ui.TinyViewModel

class MainActivity : ComponentActivity() {

  private val viewModel: TinyViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      TinyApp(viewModel = viewModel)
    }
  }
}
