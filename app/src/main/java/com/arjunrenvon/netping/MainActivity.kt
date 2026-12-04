package com.arjunrenvon.netping

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.READ_PHONE_STATE
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val viewModel: NetPingViewModel by viewModels()
    private val permissionHistory by lazy { getSharedPreferences("permissions", MODE_PRIVATE) }
    private var permissionVersion by mutableIntStateOf(0)
    private var startAfterLocationPrompt = false
    private var startOnReturn = false
    private var visible = false

    private val locationRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            updatePermissions()
            if (startAfterLocationPrompt) {
                startAfterLocationPrompt = false
                if (visible) viewModel.start() else startOnReturn = true
            }
        }

    private val phoneRequest =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { updatePermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startAfterLocationPrompt = savedInstanceState?.getBoolean("startAfterLocationPrompt") == true
        startOnReturn = savedInstanceState?.getBoolean("startOnReturn") == true
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            // Re-read platform permission state after returning from Settings or a prompt.
            val permissions = currentPermissions(permissionVersion)
            NetPingApp(
                state = state,
                permissions = permissions,
                onTest = ::startTest,
                onStop = { viewModel.stop() },
                onLocationPermission = { requestLocation(startTest = false) },
                onPhonePermission = ::requestPhone,
                onLocationSettings = { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                onRetrySave = viewModel::retrySave
            )
        }
    }

    override fun onStart() {
        super.onStart()
        visible = true
        viewModel.setForeground(true)
        permissionVersion++
        if (startOnReturn) {
            startOnReturn = false
            viewModel.start()
        }
    }

    override fun onStop() {
        visible = false
        if (!isChangingConfigurations) viewModel.stop(endedInBackground = true)
        viewModel.setForeground(false)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("startAfterLocationPrompt", startAfterLocationPrompt)
        outState.putBoolean("startOnReturn", startOnReturn)
        super.onSaveInstanceState(outState)
    }

    private fun startTest() {
        if (!hasPermission(ACCESS_FINE_LOCATION) && !permissionHistory.getBoolean("locationAsked", false)) {
            requestLocation(startTest = true)
        } else {
            viewModel.start()
        }
    }

    private fun requestLocation(startTest: Boolean) {
        if (permissionHistory.getBoolean("locationAsked", false) &&
            !shouldShowRequestPermissionRationale(ACCESS_FINE_LOCATION)) {
            openAppSettings()
        } else {
            startAfterLocationPrompt = startTest
            permissionHistory.edit { putBoolean("locationAsked", true) }
            locationRequest.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        }
    }

    private fun requestPhone() {
        if (permissionHistory.getBoolean("phoneAsked", false) &&
            !shouldShowRequestPermissionRationale(READ_PHONE_STATE)) {
            openAppSettings()
        } else {
            permissionHistory.edit { putBoolean("phoneAsked", true) }
            phoneRequest.launch(READ_PHONE_STATE)
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun updatePermissions() {
        permissionVersion++
        viewModel.refreshPermissions()
    }

    @Suppress("UNUSED_PARAMETER")
    private fun currentPermissions(version: Int) =
        DashboardPermissions(hasPermission(ACCESS_FINE_LOCATION), hasPermission(READ_PHONE_STATE))
}

internal data class DashboardPermissions(val preciseLocation: Boolean, val phoneState: Boolean)
