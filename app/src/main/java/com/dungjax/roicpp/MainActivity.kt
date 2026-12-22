package com.dungjax.roicpp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dungjax.roicpp.core.ui.theme.RoiCppTheme
import com.dungjax.roicpp.ui.IdeScreen
import com.dungjax.roicpp.ui.IdeViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val viewModel: IdeViewModel = hiltViewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()

            RoiCppTheme(darkTheme = settings.editorTheme.isDark) {
                IdeScreen(
                    widthSizeClass = windowSizeClass.widthSizeClass,
                    viewModel = viewModel
                )
            }
        }
    }
}
