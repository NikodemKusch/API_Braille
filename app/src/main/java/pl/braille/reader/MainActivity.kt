package pl.braille.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Screen() } } }
    }
}

@Composable
fun Screen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    var text by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var invert by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun process(uri: Uri) {
        lastUri = uri
        scope.launch {
            busy = true
            val (bmp, res) = withContext(Dispatchers.Default) {
                val b = loadBitmap(ctx, uri); b to BrailleRecognizer.recognize(b, invert)
            }
            bitmap = bmp; text = res.text
            info = "Wykryte kropki: ${res.dotCount}"
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::process) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let(::process)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Czytnik alfabetu Braille'a", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                val f = File(ctx.cacheDir, "photo.jpg")
                val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                cameraUri = u; camera.launch(u)
            }) { Text("Zrób zdjęcie") }
            OutlinedButton(onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Text("Z galerii") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = invert, onCheckedChange = { invert = it; lastUri?.let(::process) })
            Spacer(Modifier.width(8.dp))
            Text("Jasne kropki na ciemnym tle")
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = "Wybrany obraz",
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp))
        }
        if (info.isNotEmpty()) Text(info, style = MaterialTheme.typography.bodySmall)
        if (lastUri != null && !busy) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("Rozpoznany tekst", style = MaterialTheme.typography.labelLarge)
                    Text(text.ifEmpty { "Nie rozpoznano znaków – spróbuj ostrzejsze zdjęcie lub przełącznik powyżej." },
                        style = MaterialTheme.typography.titleMedium)
                    if (text.isNotEmpty()) TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("Kopiuj") }
                }
            }
        }
    }
}

private fun loadBitmap(ctx: Context, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)!!.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
    }
    val orientation = ctx.contentResolver.openInputStream(uri)!!.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }
    val deg = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    return if (deg == 0f) bmp
    else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
}
