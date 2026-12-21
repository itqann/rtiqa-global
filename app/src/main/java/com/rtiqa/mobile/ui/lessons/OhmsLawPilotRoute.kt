package com.rtiqa.mobile.ui.lessons

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rtiqa.core.data.datastore.dataStore
import com.rtiqa.feature.lessons.pilot.OhmsLawPilotScreen
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

@Composable
internal fun OhmsLawPilotRoute(
    userId: String?,
    isArabic: Boolean,
    writeScope: CoroutineScope,
    onBack: () -> Unit
) {
    val store = LocalContext.current.applicationContext.dataStore
    val preference = remember(userId) {
        val owner = userId?.let { "account.$it" } ?: "guest"
        stringPreferencesKey("lesson_pilot.ohms_law.v1.$owner")
    }
    var storageUnavailable by remember(preference) { mutableStateOf(false) }
    val checkpoint by produceState<String?>(null, store, preference) {
        value = try {
            // Queue the read behind any checkpoint still saving from the previous visit.
            store.updateData { it }[preference].orEmpty()
        } catch (_: IOException) {
            storageUnavailable = true
            ""
        }
    }

    val initialCheckpoint = checkpoint
    if (initialCheckpoint == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else {
        OhmsLawPilotScreen(
            isArabic = isArabic,
            initialCheckpoint = initialCheckpoint,
            onCheckpoint = { next ->
                // The app scope keeps the write alive when the learner returns to the catalogue.
                writeScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        store.edit { it[preference] = next }
                        storageUnavailable = false
                    } catch (_: IOException) {
                        storageUnavailable = true
                    }
                }
            },
            storageUnavailable = storageUnavailable,
            onBack = onBack
        )
    }
}
