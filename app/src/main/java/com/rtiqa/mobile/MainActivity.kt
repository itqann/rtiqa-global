package com.rtiqa.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rtiqa.mobile.ui.navigation.RtiqaApp
import com.rtiqa.mobile.ui.theme.RtiqaTheme
import com.rtiqa.mobile.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mainViewModel: MainViewModel = viewModel()
            val userProfile by mainViewModel.userProfile.collectAsState()
            RtiqaTheme(darkTheme = userProfile.isDarkMode) {
                RtiqaApp(mainViewModel = mainViewModel)
            }
        }
    }
}

