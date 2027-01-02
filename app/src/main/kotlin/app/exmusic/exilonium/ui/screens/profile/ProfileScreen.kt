package app.exmusic.exilonium.ui.screens.profile

import android.app.Activity
import android.accounts.AccountManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import app.exmusic.exilonium.ui.components.themed.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.exmusic.core.ui.LocalAppearance
import app.exmusic.exilonium.LocalPlayerAwareWindowInsets
import app.exmusic.exilonium.BuildConfig
import app.exmusic.exilonium.Database
import app.exmusic.exilonium.R
import app.exmusic.exilonium.profile.LocalProfile
import app.exmusic.exilonium.profile.LocalProfileStore
import app.exmusic.exilonium.auth.DeviceIdentity
import app.exmusic.exilonium.ui.components.themed.HeaderIconButton
import app.exmusic.exilonium.ui.screens.Route
import app.exmusic.compose.routing.RouteHandler
import coil3.compose.AsyncImage
import com.huawei.hms.api.HuaweiApiAvailability
import com.huawei.hms.support.account.AccountAuthManager
import com.huawei.hms.support.account.request.AccountAuthParams
import com.huawei.hms.support.account.request.AccountAuthParamsHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

@Route
@Composable
fun ProfileScreen() {
    RouteHandler(listenToGlobalEmitter = false) {
        Content {
            ProfileScreenContent(onBack = pop)
        }
    }
}

@Composable
private fun ProfileScreenContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val (palette, typography) = LocalAppearance.current
    val scope = rememberCoroutineScope()
    val initial = remember { LocalProfileStore.load(context) }
    val likedSongCount by remember { Database.favorites().map { it.size } }.collectAsState(initial = 0)
    val reachedLikeMilestone = if (likedSongCount < 100) {
        likedSongCount / 10 * 10
    } else {
        likedSongCount / 100 * 100
    }
    val nextLikeMilestone = if (likedSongCount < 100) {
        (likedSongCount / 10 + 1) * 10
    } else {
        (likedSongCount / 100 + 1) * 100
    }
    var displayName by rememberSaveable { mutableStateOf(initial.displayName) }
    var username by rememberSaveable {
        mutableStateOf(initial.username.filter { it.isLetterOrDigit() || it == '_' }.take(24))
    }
    var avatarPath by rememberSaveable { mutableStateOf(initial.avatarPath) }
    var avatarSourcePath by rememberSaveable {
        mutableStateOf(initial.avatarSourcePath.ifBlank { initial.avatarPath })
    }
    var highDefinition by rememberSaveable { mutableStateOf(initial.highDefinitionAvatar) }
    var animatedAvatarPreserved by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }
    var authProvider by rememberSaveable { mutableStateOf(initial.authProvider) }
    var authError by remember { mutableStateOf<String?>(null) }
    var isAuthenticating by remember { mutableStateOf(false) }
    LaunchedEffect(avatarSourcePath, highDefinition) {
        animatedAvatarPreserved = if (highDefinition || avatarSourcePath.isBlank()) {
            false
        } else {
            withContext(Dispatchers.IO) {
                val source = File(avatarSourcePath)
                source.extension.equals("gif", true) ||
                    (source.extension.equals("webp", true) && isAnimatedWebP(source))
            }
        }
    }
    val safeInsets = LocalPlayerAwareWindowInsets.current
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
        .asPaddingValues()

    fun persistIdentity(identity: DeviceIdentity) {
        val current = LocalProfileStore.currentProfile
        val emailName = identity.email.substringBefore('@')
        val generatedUsername = emailName
            .lowercase(Locale.ROOT)
            .filter { it.isLetterOrDigit() || it == '_' }
            .take(24)
            .ifBlank { "user" }
        val updatedName = current.displayName.ifBlank {
            identity.displayName.ifBlank { emailName.ifBlank { generatedUsername } }
        }
        val updated = current.copy(
            displayName = updatedName,
            username = generatedUsername,
            authProvider = identity.provider,
            providerSubject = identity.subject
        )
        if (LocalProfileStore.save(context, updated)) {
            displayName = updated.displayName
            username = updated.username
            authProvider = updated.authProvider
            saved = true
            authError = null
        } else {
            authError = context.getString(R.string.profile_save_failed)
        }
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isAuthenticating = false
        if (result.resultCode != Activity.RESULT_OK) {
            authError = context.getString(R.string.auth_cancelled)
        } else {
            val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME).orEmpty().trim()
            if (email.isBlank()) {
                authError = context.getString(R.string.auth_failed)
            } else {
                persistIdentity(
                    DeviceIdentity(
                        provider = "google",
                        subject = email,
                        displayName = "",
                        email = email
                    )
                )
            }
        }
    }

    val huaweiSignInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        isAuthenticating = false
        if (result.resultCode != Activity.RESULT_OK) {
            authError = context.getString(R.string.auth_cancelled)
        } else {
            val tokenResult = runCatching {
                AccountAuthManager.parseAuthResultFromIntent(result.data)
            }.getOrNull()
            if (tokenResult == null || !tokenResult.isSuccessful) {
                authError = tokenResult?.exception?.message?.takeIf(String::isNotBlank)
                    ?: context.getString(R.string.auth_failed)
            } else {
                val authAccount = tokenResult.result
                val openId = authAccount.openId.orEmpty()
                if (openId.isBlank()) {
                    authError = context.getString(R.string.auth_failed)
                } else {
                    persistIdentity(
                        DeviceIdentity(
                            provider = "huawei",
                            subject = openId,
                            displayName = authAccount.displayName.orEmpty(),
                            email = authAccount.email.orEmpty().ifBlank { openId }
                        )
                    )
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
            isProcessing = true
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    val extension = when {
                        mime.equals("image/gif", true) -> "gif"
                        mime.equals("image/png", true) -> "png"
                        mime.equals("image/webp", true) -> "webp"
                        else -> "jpg"
                    }
                    val folder = File(context.filesDir, "profile").apply { mkdirs() }
                    val source = File(folder, "source_${System.currentTimeMillis()}.$extension")
                    context.contentResolver.openInputStream(uri).use { input ->
                        FileOutputStream(source).use { output ->
                            requireNotNull(input) { "Cannot open selected image" }.copyTo(output)
                        }
                    }
                    require(source.length() in 1..(25L * 1024L * 1024L)) { "Profile image is too large." }
                    source.absolutePath to createAvatarVariant(source, highDefinition)
                }.getOrNull()
            }
            result?.let { (source, variant) ->
                avatarSourcePath = source
                avatarPath = variant
                saved = false
            }
            isProcessing = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background0)
            .verticalScroll(rememberScrollState())
            .padding(safeInsets),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            HeaderIconButton(onClick = onBack, icon = R.drawable.chevron_back)
            BasicText(stringResource(R.string.profile), style = typography.l.copy(color = palette.text))
        }

        Surface(
            color = palette.background1,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(20.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(112.dp)
                        .clip(CircleShape)
                        .background(palette.background2)
                ) {
                    val avatar = avatarPath.takeIf { it.isNotBlank() }?.let(::File)
                    if (avatar?.exists() == true) {
                        AsyncImage(
                            model = avatar,
                            contentDescription = stringResource(R.string.profile_photo),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        BasicText(
                            text = displayName.firstOrNull()?.uppercase() ?: "?",
                            style = typography.l.copy(color = palette.textSecondary)
                        )
                    }
                }
                Button(
                    onClick = { photoPicker.launch(arrayOf("image/*")) },
                    enabled = !isProcessing
                ) {
                    Text(stringResource(R.string.choose_profile_photo))
                }
                BasicText(
                    text = stringResource(R.string.profile_photo_quality_note),
                    style = typography.xs.copy(color = palette.textSecondary)
                )
            }
        }

        Surface(
            color = palette.background1,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        text = stringResource(R.string.favorites),
                        style = typography.s.copy(color = palette.textSecondary)
                    )
                    BasicText(
                        text = likedSongCount.toString(),
                        style = typography.xxl.copy(color = palette.text)
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    BasicText(
                        text = reachedLikeMilestone.toString(),
                        style = typography.l.copy(color = palette.accent)
                    )
                    BasicText(
                        text = nextLikeMilestone.toString(),
                        style = typography.xs.copy(color = palette.textSecondary)
                    )
                }
            }
        }

        Surface(
            color = palette.background1,
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it.take(48); saved = false },
                    label = { Text(stringResource(R.string.display_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(24)
                        saved = false
                    },
                    label = { Text(stringResource(R.string.username)) },
                    prefix = { Text("@") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                BasicText(
                    text = stringResource(R.string.username_no_spaces_hint),
                    style = typography.xs.copy(color = palette.textSecondary)
                )
                androidx.compose.material3.Switch(
                    checked = highDefinition,
                    enabled = !isProcessing && avatarSourcePath.isNotBlank(),
                    onCheckedChange = { selected ->
                        val source = avatarSourcePath.takeIf { it.isNotBlank() }?.let(::File)
                        if (source?.isFile == true) scope.launch {
                            isProcessing = true
                            val variant = withContext(Dispatchers.IO) {
                                runCatching { createAvatarVariant(source, selected) }.getOrNull()
                            }
                            if (variant != null) {
                                highDefinition = selected
                                avatarPath = variant
                                saved = false
                            }
                            isProcessing = false
                        }
                    }
                )
                BasicText(
                    text = stringResource(
                        if (highDefinition) R.string.avatar_quality_hd else R.string.avatar_quality_sd
                    ),
                    style = typography.s.copy(color = palette.text)
                )
                if (animatedAvatarPreserved) {
                    BasicText(
                        text = stringResource(R.string.avatar_animated_sd_note),
                        style = typography.xs.copy(color = palette.textSecondary)
                    )
                }
                if (authProvider.isNotBlank()) {
                    BasicText(
                        text = stringResource(
                            R.string.signed_in_with_provider,
                            authProvider.replaceFirstChar { it.uppercase() }
                        ),
                        style = typography.s.copy(color = palette.accent)
                    )
                    Button(
                        onClick = {
                            val current = LocalProfileStore.currentProfile
                            if (
                                LocalProfileStore.save(
                                    context,
                                    current.copy(authProvider = "", providerSubject = "")
                                )
                            ) {
                                authProvider = ""
                                saved = false
                            }
                        },
                        enabled = !isAuthenticating && !isProcessing,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(stringResource(R.string.sign_out_local)) }
                } else {
                    Button(
                        onClick = {
                            val activity = context.findActivity()
                            if (activity == null) {
                                authError = context.getString(R.string.auth_failed)
                            } else {
                                authError = null
                                isAuthenticating = true
                                runCatching {
                                    googleSignInLauncher.launch(
                                        AccountManager.newChooseAccountIntent(
                                            null,
                                            null,
                                            arrayOf("com.google"),
                                            null,
                                            null,
                                            null,
                                            null
                                        )
                                    )
                                }.onFailure { error ->
                                    isAuthenticating = false
                                    authError = error.message?.takeIf(String::isNotBlank)
                                        ?: context.getString(R.string.auth_failed)
                                }
                            }
                        },
                        enabled = !isAuthenticating && !isProcessing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_google_logo),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(stringResource(R.string.sign_in_with_google))
                        }
                    }
                    Button(
                        onClick = {
                            val activity = context.findActivity()
                            val huaweiServicesAvailable = activity != null && runCatching {
                                HuaweiApiAvailability.getInstance()
                                    .isHuaweiMobileServicesAvailable(activity) == 0
                            }.getOrDefault(false)

                            when {
                                activity != null && !huaweiServicesAvailable -> {
                                    authError = context.getString(R.string.huawei_not_available)
                                }
                                activity == null -> {
                                    authError = context.getString(R.string.auth_failed)
                                }
                                BuildConfig.HUAWEI_APP_ID.isBlank() -> {
                                    authError = context.getString(R.string.huawei_oauth_missing_config)
                                }
                                else -> {
                                    authError = null
                                    runCatching {
                                        val params = AccountAuthParamsHelper(
                                            AccountAuthParams.DEFAULT_AUTH_REQUEST_PARAM
                                        ).setId().setEmail().setProfile().createParams()
                                        val service = AccountAuthManager.getService(activity, params)
                                        isAuthenticating = true
                                        huaweiSignInLauncher.launch(service.signInIntent)
                                    }.onFailure { error ->
                                        isAuthenticating = false
                                        authError = error.message?.takeIf(String::isNotBlank)
                                            ?: context.getString(R.string.auth_failed)
                                    }
                                }
                            }
                        },
                        enabled = !isAuthenticating && !isProcessing,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_huawei_logo),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(stringResource(R.string.sign_in_with_huawei))
                        }
                    }
                }
                authError?.let {
                    BasicText(text = it, style = typography.xs.copy(color = palette.accent))
                }
                BasicText(
                    text = stringResource(R.string.local_profile_encryption),
                    style = typography.xs.copy(color = palette.textSecondary)
                )
                Button(
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            saved = withContext(Dispatchers.IO) {
                                LocalProfileStore.save(
                                    context,
                                    LocalProfile(
                                        displayName = displayName.trim(),
                                        username = username.trim(),
                                        avatarPath = avatarPath,
                                        avatarSourcePath = avatarSourcePath,
                                        highDefinitionAvatar = highDefinition,
                                        authProvider = authProvider,
                                        providerSubject = LocalProfileStore.currentProfile.providerSubject
                                    )
                                )
                            }
                            isProcessing = false
                        }
                    },
                    enabled = displayName.isNotBlank() && isValidUsername(username) && !isProcessing && !isAuthenticating,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.save_profile))
                }
                if (saved) BasicText(
                    text = stringResource(R.string.profile_saved),
                    style = typography.xs.copy(color = palette.accent)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        BasicText(
            text = stringResource(
                R.string.device_info,
                Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() },
                Build.MODEL.orEmpty(),
                Build.VERSION.RELEASE.orEmpty()
            ),
            style = typography.xs.copy(color = palette.textSecondary),
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(12.dp))
    }
}

private fun isValidUsername(value: String): Boolean =
    value.length in 1..24 && value.all { it.isLetterOrDigit() || it == '_' }

private fun createAvatarVariant(source: File, highDefinition: Boolean): String {
    val extension = source.extension.lowercase()
    // Do not flatten animated GIF/WebP files during SD conversion.
    if (
        highDefinition || extension == "gif" ||
        (extension == "webp" && isAnimatedWebP(source))
    ) {
        return source.absolutePath
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(source.absolutePath, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image format" }
    val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight, 640)
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = BitmapFactory.decodeFile(source.absolutePath, options)
        ?: error("Unsupported image format")
    val output = File(source.parentFile, "${source.nameWithoutExtension}_sd.webp")
    try {
        FileOutputStream(output).use { stream ->
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= 30) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            check(bitmap.compress(format, 82, stream)) { "Image compression failed" }
        }
    } finally {
        bitmap.recycle()
    }
    return output.absolutePath
}

private fun calculateSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    var sample = 1
    val largestSide = maxOf(width, height)
    while (largestSide / sample > maxDimension) {
        sample *= 2
    }
    return sample.coerceAtLeast(1)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}


private fun isAnimatedWebP(file: File): Boolean = runCatching {
    val header = ByteArray(1024 * 1024)
    val count = file.inputStream().use { it.read(header) }
    if (count < 16) return@runCatching false
    val data = header.copyOf(count)
    fun hasChunk(chunk: String): Boolean {
        val bytes = chunk.toByteArray(Charsets.US_ASCII)
        return data.indices.any { index ->
            index + bytes.size <= data.size && bytes.indices.all { offset -> data[index + offset] == bytes[offset] }
        }
    }
    hasChunk("ANIM") || hasChunk("ANMF")
}.getOrDefault(false)
