package com.jetamp.syndicate_app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jetamp.syndicate_app.BuildConfig
import com.jetamp.syndicate_app.data.SyndicApiClient
import com.jetamp.syndicate_app.data.UserProfile
import com.jetamp.syndicate_app.data.healthCheck
import com.jetamp.syndicate_app.data.login
import com.jetamp.syndicate_app.data.register
import com.jetamp.syndicate_app.ui.theme.SyndicButton
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicDivider
import com.jetamp.syndicate_app.ui.theme.SyndicOutlinedButton
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import com.jetamp.syndicate_app.ui.theme.SyndicTextField
import kotlinx.coroutines.launch

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding

@Composable
fun AuthScreen(
    api: SyndicApiClient,
    onAuthenticated: (UserProfile) -> Unit
) {
    val scope = rememberCoroutineScope()
    var isRegister by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(api.baseUrl) }
    var showServerConfig by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SyndicColors.Obsidian)
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "SYNDIC",
                color = SyndicColors.Alabaster,
                fontSize = 36.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 6.sp
            )
            Text(
                text = if (isRegister) "PROVISION NEW 8-CHAR PIN" else "AUTHENTICATE DEVICE",
                color = SyndicColors.Silver,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                letterSpacing = 1.4.sp
            )

            Spacer(modifier = Modifier.height(28.dp))

            // Mode Switcher Tabs (pill segmented control)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SyndicShapes.Pill)
                    .background(SyndicColors.SurfaceElevated)
                    .padding(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SyndicShapes.Pill)
                        .background(if (!isRegister) SyndicColors.PureBlack else Color.Transparent)
                        .clickable { isRegister = false; statusMessage = null }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "SIGN IN",
                        color = if (!isRegister) SyndicColors.Obsidian else SyndicColors.Silver,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.6.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(SyndicShapes.Pill)
                        .background(if (isRegister) SyndicColors.PureBlack else Color.Transparent)
                        .clickable { isRegister = true; statusMessage = null }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "REGISTER",
                        color = if (isRegister) SyndicColors.Obsidian else SyndicColors.Silver,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.6.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (isRegister) {
                SyndicTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = "Display Name",
                    placeholder = "e.g. Wildan"
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            SyndicTextField(
                value = email,
                onValueChange = { email = it },
                label = "Email",
                placeholder = "user@syndic.app",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
            )

            Spacer(modifier = Modifier.height(14.dp))

            SyndicTextField(
                value = password,
                onValueChange = { password = it },
                label = "Password",
                placeholder = "Min. 6 characters",
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
            )

            if (statusMessage != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(SyndicShapes.Field)
                        .background(SyndicColors.SurfaceElevated)
                        .padding(12.dp)
                ) {
                    Text(
                        text = statusMessage!!,
                        color = SyndicColors.PureBlack,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            SyndicButton(
                text = when {
                    loading -> "CONNECTING..."
                    isRegister -> "PROVISION PIN & REGISTER"
                    else -> "AUTHENTICATE"
                },
                enabled = !loading && email.isNotBlank() && password.length >= 6 && (!isRegister || displayName.isNotBlank()),
                onClick = {
                    scope.launch {
                        loading = true
                        statusMessage = null
                        api.baseUrl = serverUrl
                        if (isRegister) {
                            api.register(email.trim(), password, displayName.trim())
                                .onSuccess { user ->
                                    api.login(email.trim(), password)
                                        .onSuccess { authed -> onAuthenticated(authed) }
                                        .onFailure { statusMessage = "PIN ${user.pin} created. Sign in failed: ${it.message}" }
                                }
                                .onFailure { statusMessage = it.message ?: "Registration failed" }
                        } else {
                            api.login(email.trim(), password)
                                .onSuccess { authed -> onAuthenticated(authed) }
                                .onFailure { statusMessage = it.message ?: "Authentication failed" }
                        }
                        loading = false
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (BuildConfig.DEBUG) {
            Spacer(modifier = Modifier.height(24.dp))

            // Server Endpoint Config (Debug builds only)
            Column(modifier = Modifier.fillMaxWidth()) {
                SyndicDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showServerConfig = !showServerConfig },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ENDPOINT: ${api.baseUrl}",
                        color = SyndicColors.Ash,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp
                    )
                    Text(
                        text = if (showServerConfig) "HIDE" else "CONFIG",
                        color = SyndicColors.Silver,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (showServerConfig) {
                    Spacer(modifier = Modifier.height(12.dp))
                    SyndicTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = "Backend URL (USB: http://127.0.0.1:4000)",
                        monospace = true
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        SyndicOutlinedButton(
                            text = "SAVE & TEST",
                            onClick = {
                                scope.launch {
                                    api.baseUrl = serverUrl
                                    statusMessage = api.healthCheck().fold(
                                        onSuccess = { "OK: $it" },
                                        onFailure = { "ERR: ${it.message}" }
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        SyndicOutlinedButton(
                            text = "USB DEFAULT",
                            onClick = {
                                serverUrl = "http://127.0.0.1:4000"
                                api.baseUrl = serverUrl
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
