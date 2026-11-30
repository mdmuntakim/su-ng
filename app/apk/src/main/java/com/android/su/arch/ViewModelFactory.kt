package com.android.su.arch

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.android.su.core.di.ServiceLocator
import com.android.su.ui.deny.DenyListViewModel
import com.android.su.ui.flash.FlashViewModel
import com.android.su.ui.home.HomeViewModel
import com.android.su.ui.install.InstallViewModel
import com.android.su.ui.log.LogViewModel
import com.android.su.ui.module.ActionViewModel
import com.android.su.ui.module.ModuleViewModel
import com.android.su.ui.settings.SettingsViewModel
import com.android.su.ui.superuser.SuperuserGrantViewModel
import com.android.su.ui.superuser.SuperuserViewModel

val VMFactory: ViewModelProvider.Factory = viewModelFactory {
    initializer { HomeViewModel(ServiceLocator.networkService) }
    initializer { LogViewModel(ServiceLocator.logRepo) }
    initializer { SuperuserViewModel(ServiceLocator.policyDB) }
    initializer { SuperuserGrantViewModel(ServiceLocator.policyDB) }
    initializer { InstallViewModel(ServiceLocator.networkService, ServiceLocator.firmwareCrawler) }
    initializer { DenyListViewModel() }
    initializer { FlashViewModel(createSavedStateHandle()) }
    initializer { ActionViewModel(createSavedStateHandle()) }
    initializer { ModuleViewModel() }
    initializer { SettingsViewModel() }
}
