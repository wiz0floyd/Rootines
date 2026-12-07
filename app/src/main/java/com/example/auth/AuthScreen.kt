package com.example.auth

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.ui.theme.AsyncDrawableImage
import com.example.ui.theme.LocalSketchbookColors
import com.example.ui.theme.PencilBox
import com.example.ui.theme.PencilSwatch
import com.example.ui.theme.SketchIconBadge
import com.example.ui.theme.SketchPrimaryButton
import com.example.ui.theme.SketchSecondaryButton
import com.example.ui.theme.SketchbookPaperBackground
import com.example.ui.theme.pencilBorder
import com.example.ui.theme.pencilWashBackground
import kotlinx.coroutines.delay

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit,
    onSkipSignIn: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { lazy { CredentialManager.create(context) } }
    val sketch = LocalSketchbookColors.current

    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        // Wait for the first UI frame to commit before starting Credential Manager IPC
        // so system dialogs never collide with MainActivity's initial SurfaceSyncGroup.
        withFrameNanos { }
        delay(300L)
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager.value,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { /* Wait for interactive button tap */ },
            scope = scope
        )
    }

    SketchbookPaperBackground(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(8.dp))

                // Storybook welcome tree illustration framed on warm textured cardstock
                val frameShadow = if (sketch.isDark) Color(0x55080A12) else sketch.vineGreen.copy(alpha = 0.18f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(244.dp)
                        .pencilWashBackground(
                            paperBase = Color(0xFFFBF6E9),
                            washColor = PencilBox.Mint.fill,
                            cornerRadius = 30.dp,
                            shadowColor = frameShadow,
                            hatchAlpha = 0.08f
                        )
                        .pencilBorder(
                            color = sketch.vineGreen.copy(alpha = 0.85f),
                            cornerRadius = 30.dp,
                            strokeWidth = 2.6.dp,
                            seed = 0.5f
                        )
                        .padding(8.dp)
                ) {
                    AsyncDrawableImage(
                        resId = R.drawable.img_welcome_tree_1795998645383,
                        contentDescription = "Illustration of the Rootines growing tree with colorful stepping stones",
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(22.dp)),
                        contentScale = ContentScale.Crop,
                        targetMaxSize = 360.dp
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = stringResource(id = R.string.app_name),
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = stringResource(id = R.string.tagline),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Value highlights card with soft colored-pencil shading
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pencilWashBackground(
                            paperBase = MaterialTheme.colorScheme.surface,
                            washColor = PencilBox.Gold.fill,
                            cornerRadius = 24.dp,
                            shadowColor = if (sketch.isDark) Color(0x44080A12) else sketch.barkBrown.copy(alpha = 0.12f),
                            hatchAlpha = if (sketch.isDark) 0.10f else 0.08f
                        )
                        .pencilBorder(
                            color = sketch.barkBrown.copy(alpha = 0.55f),
                            cornerRadius = 24.dp,
                            strokeWidth = 2.dp,
                            seed = 1.6f
                        )
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WelcomeFeatureRow(
                            icon = Icons.Rounded.Park,
                            swatch = PencilBox.Mint,
                            text = "Watch your tree grow with every on-time routine"
                        )
                        WelcomeFeatureRow(
                            icon = Icons.Rounded.AutoAwesome,
                            swatch = PencilBox.Gold,
                            text = "Popping stars & flexible bedtime books when running late"
                        )
                        WelcomeFeatureRow(
                            icon = Icons.Rounded.MusicNote,
                            swatch = PencilBox.Coral,
                            text = "Gentle chimes & big visual countdown bars"
                        )
                        WelcomeFeatureRow(
                            icon = Icons.Rounded.CloudDone,
                            swatch = PencilBox.Sky,
                            text = stringResource(id = R.string.sign_in_subtitle)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(22.dp))

                if (errorMessage != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = errorMessage ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                SketchPrimaryButton(
                    onClick = {
                        errorMessage = null
                        isLoading = true
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager.value,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = {
                                isLoading = false
                            }
                        )
                    },
                    enabled = !isLoading,
                    fillColor = MaterialTheme.colorScheme.primary,
                    strokeColor = if (sketch.isDark) PencilBox.Mint.fill else Color(0xFF1D4D25),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    cornerRadius = 22.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(id = R.string.signing_in),
                            style = MaterialTheme.typography.titleLarge
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "G",
                                style = MaterialTheme.typography.titleMedium,
                                color = PencilBox.Mint.stroke
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(id = R.string.sign_in_with_google),
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                SketchSecondaryButton(
                    onClick = onSkipSignIn,
                    enabled = !isLoading,
                    tintColor = sketch.barkBrown,
                    strokeColor = sketch.barkBrown,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    cornerRadius = 20.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("skip_sign_in_button")
                ) {
                    Text(
                        text = stringResource(id = R.string.continue_local_only),
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(id = R.string.local_only_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun WelcomeFeatureRow(
    icon: ImageVector,
    swatch: PencilSwatch,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SketchIconBadge(
            icon = icon,
            contentDescription = null,
            swatch = swatch,
            size = 40.dp,
            iconSize = 21.dp
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
