package com.expressive.music

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expressive.music.data.repo.AccentPalette
import com.expressive.music.data.repo.ThemeMode
import com.expressive.music.data.source.VkMusicSource
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.navigation.AppRoot
import com.expressive.music.ui.theme.MusicTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var permissionLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>? = null
    private val authScope = CoroutineScope(Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as MusicApp).container

        // открытие ссылок извне (браузер, мессенджеры)
        handleViewIntent(intent, container)

        val launcher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
        permissionLauncher = launcher

        setContent {
            val themeMode by container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)
            val accentPalette by container.preferences.accentPalette
                .collectAsStateWithLifecycle(initialValue = AccentPalette.MINT)
            val pureBlack by container.preferences.pureBlack
                .collectAsStateWithLifecycle(initialValue = false)
            MusicTheme(
                themeMode = themeMode,
                accentPalette = accentPalette,
                pureBlack = pureBlack,
            ) {
                CompositionLocalProvider(LocalApp provides container) {
                    AppRoot(
                        onRequestPermissions = { launcher.launch(requiredPermissions()) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleViewIntent(intent, (application as MusicApp).container)
    }

    private fun handleViewIntent(intent: Intent?, container: com.expressive.music.di.AppContainer) {
        val data = intent?.data
        if (data?.scheme == VkMusicSource.REDIRECT_SCHEME) {
            val redirect = VkMusicSource.parseRedirect(data.toString())
            val token = redirect.token
            val code = redirect.code
            when {
                !token.isNullOrBlank() -> {
                    authScope.launch {
                        container.preferences.setVkToken(token)
                        Toast.makeText(
                            this@MainActivity,
                            "VK Музыка подключена",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                !redirect.silentToken.isNullOrBlank() -> {
                    val silent = redirect.silentToken.orEmpty()
                    authScope.launch {
                        val deviceId = container.preferences.vkDeviceIdOnce()
                        val result = runCatching {
                            VkMusicSource.exchangeSilentToken(
                                silentToken = silent,
                                uuid = redirect.uuid,
                                deviceId = deviceId,
                            )
                        }
                        result.fold(
                            onSuccess = { accessToken ->
                                container.preferences.setVkToken(accessToken)
                                Toast.makeText(
                                    this@MainActivity,
                                    "VK Музыка подключена",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onFailure = { error ->
                                Toast.makeText(
                                    this@MainActivity,
                                    error.message ?: "VK не вернул access_token",
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    }
                }
                !code.isNullOrBlank() -> {
                    authScope.launch {
                        val result = runCatching { VkMusicSource.exchangeCode(code) }
                        result.fold(
                            onSuccess = { accessToken ->
                                container.preferences.setVkToken(accessToken)
                                Toast.makeText(
                                    this@MainActivity,
                                    "VK Музыка подключена",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onFailure = { error ->
                                Toast.makeText(
                                    this@MainActivity,
                                    error.message ?: "VK не вернул access_token",
                                    Toast.LENGTH_LONG,
                                ).show()
                            },
                        )
                    }
                }
                else -> {
                    val message = redirect.error
                        ?.takeIf { it.isNotBlank() }
                        ?: "VK не вернул код авторизации — попробуйте войти ещё раз"
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        val url = intent?.dataString?.takeIf { it.startsWith("http") } ?: return
        container.pendingExternalUrl.value = url
    }

    private fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.POST_NOTIFICATIONS,
        )

        else -> {
            val permissions = mutableListOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= 28) {
                permissions += Manifest.permission.WRITE_EXTERNAL_STORAGE
            }
            permissions.toTypedArray()
        }
    }

    override fun onResume() {
        super.onResume()
        // уведомление о воспроизведении — единственное, что просим автоматически
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) permissionLauncher?.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }
}
