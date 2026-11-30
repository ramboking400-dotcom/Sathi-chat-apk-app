package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.data.model.DecryptedMessageUi
import com.example.data.model.MessageType
import com.example.security.SecureScreenEffect
import com.example.ui.theme.MintGreen
import com.example.ui.theme.NavyBackground
import com.example.ui.theme.NavySurface
import com.example.ui.theme.TextPrimaryDark
import com.example.ui.theme.TextSecondaryDark
import java.io.File
import java.util.UUID

@Composable
fun InAppCameraCaptureScreen(
    onPhotoCaptured: (File) -> Unit,
    onCancel: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var useFrontCamera by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    BackHandler(onBack = onCancel)

    Box(modifier = Modifier.fillMaxSize().background(NavyBackground)) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx)
            },
            update = { previewView ->
                val providerFuture = ProcessCameraProvider.getInstance(context)
                providerFuture.addListener({
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().apply {
                        setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    imageCapture = capture
                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                    }
                }, ContextCompat.getMainExecutor(context))
            },
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 42.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = TextPrimaryDark)
            }
            IconButton(onClick = { useFrontCamera = !useFrontCamera }) {
                Icon(Icons.Rounded.Cameraswitch, contentDescription = "Switch camera", tint = MintGreen)
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp)
        ) {
            IconButton(
                onClick = {
                    val outFile = File(context.cacheDir, "cam_${UUID.randomUUID()}.jpg")
                    val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                    imageCapture?.takePicture(
                        opts,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                onPhotoCaptured(outFile)
                            }

                            override fun onError(exception: ImageCaptureException) {}
                        }
                    )
                },
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MintGreen)
                    .testTag("camera_shutter_button")
            ) {
                Icon(Icons.Rounded.CameraAlt, contentDescription = "Take Photo", tint = NavyBackground, modifier = Modifier.size(34.dp))
            }
        }
    }
}

// --- 8. PHOTO & VIDEO VIEWER (No Download/Save Button, FLAG_SECURE Active) ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    message: DecryptedMessageUi,
    decryptFile: suspend (DecryptedMessageUi) -> Result<File>,
    onCaptureDetected: (String) -> Unit,
    onBack: () -> Unit
) {
    var decryptedFile by remember { mutableStateOf<File?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    SecureScreenEffect(enabled = true, onCaptureDetected = onCaptureDetected)
    BackHandler(onBack = onBack)

    LaunchedEffect(message.id) {
        decryptFile(message)
            .onSuccess { decryptedFile = it }
            .onFailure { errorText = it.localizedMessage ?: "Failed to decrypt media" }
    }

    DisposableEffect(decryptedFile) {
        onDispose {
            decryptedFile?.delete()
        }
    }

    Scaffold(
        containerColor = NavyBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(message.mediaFileName ?: "Secure Media", color = TextPrimaryDark)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = MintGreen, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Protected In-App View • Export Disabled", color = MintGreen, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("media_viewer_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimaryDark)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NavySurface)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                errorText != null -> Text(errorText!!, color = MaterialTheme.colorScheme.error)
                decryptedFile == null -> CircularProgressIndicator(color = MintGreen)
                message.messageType == MessageType.IMAGE -> {
                    AsyncImage(
                        model = decryptedFile,
                        contentDescription = "Decrypted Photo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                else -> {
                    val fileUri = Uri.fromFile(decryptedFile!!)
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(fileUri)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

// --- 9. DOCUMENT VIEWER (PDF Renderer + Text Viewer, No Download/Save, FLAG_SECURE) ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    message: DecryptedMessageUi,
    decryptFile: suspend (DecryptedMessageUi) -> Result<File>,
    onCaptureDetected: (String) -> Unit,
    onBack: () -> Unit
) {
    var decryptedFile by remember { mutableStateOf<File?>(null) }
    var pdfPages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var textPreview by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    SecureScreenEffect(enabled = true, onCaptureDetected = onCaptureDetected)
    BackHandler(onBack = onBack)

    LaunchedEffect(message.id) {
        decryptFile(message)
            .onSuccess { file ->
                decryptedFile = file
                val isPdf = (message.mediaMimeType == "application/pdf") ||
                    file.name.endsWith(".pdf", ignoreCase = true)
                if (isPdf) {
                    runCatching {
                        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                        val renderer = PdfRenderer(pfd)
                        val pages = mutableListOf<Bitmap>()
                        val count = minOf(renderer.pageCount, 12)
                        for (i in 0 until count) {
                            renderer.openPage(i).use { page ->
                                val bmp = Bitmap.createBitmap(
                                    page.width * 2,
                                    page.height * 2,
                                    Bitmap.Config.ARGB_8888
                                )
                                bmp.eraseColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                pages.add(bmp)
                            }
                        }
                        renderer.close()
                        pfd.close()
                        pdfPages = pages
                    }.onFailure {
                        errorText = "Could not render PDF: ${it.localizedMessage}"
                    }
                } else {
                    textPreview = runCatching { file.readText().take(25_000) }
                        .getOrElse { "Encrypted binary file (${file.length()} bytes). In-app preview only." }
                }
            }
            .onFailure { errorText = it.localizedMessage ?: "Decryption failed" }
    }

    DisposableEffect(decryptedFile) {
        onDispose { decryptedFile?.delete() }
    }

    Scaffold(
        containerColor = NavyBackground,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(message.mediaFileName ?: "Encrypted Document", color = TextPrimaryDark)
                        Text(
                            "In-App Secure Document Viewer • Export Disabled",
                            color = MintGreen,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("doc_viewer_back")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimaryDark)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = NavySurface)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            when {
                errorText != null -> Text(errorText!!, color = MaterialTheme.colorScheme.error)
                pdfPages.isNotEmpty() -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(pdfPages) { pageBmp ->
                            Image(
                                bitmap = pageBmp.asImageBitmap(),
                                contentDescription = "PDF Page",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                textPreview != null -> {
                    Text(
                        text = textPreview!!,
                        color = TextPrimaryDark,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp)
                    )
                }
                else -> CircularProgressIndicator(color = MintGreen)
            }
        }
    }
}
