package id.musenexus.app.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/**
 * Lightweight manual DI ViewModelProvider.Factory helper avoiding reflection/Hilt overhead on 6 GB RAM devices.
 */
@Suppress("UNCHECKED_CAST")
fun <T : ViewModel> viewModelFactory(creator: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = creator() as VM
    }
