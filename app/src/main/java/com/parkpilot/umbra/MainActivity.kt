package com.parkpilot.umbra

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.parkpilot.umbra.ui.harness.HarnessScreen
import com.parkpilot.umbra.ui.harness.HarnessViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    internal val viewModel: HarnessViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HarnessScreen(viewModel) }
    }

    override fun onStop() {
        super.onStop()
        viewModel.player.pause()
    }
}
