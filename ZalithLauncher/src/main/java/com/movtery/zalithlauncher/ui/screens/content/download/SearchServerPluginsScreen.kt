package com.movtery.zalithlauncher.ui.screens.content.download

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.game.download.plugins.HangarPluginRepository
import com.movtery.zalithlauncher.game.download.plugins.HangarProject
import com.movtery.zalithlauncher.game.download.plugins.HangarVersion
import com.movtery.zalithlauncher.game.download.plugins.ServerPluginJarVerifier
import com.movtery.zalithlauncher.ui.components.OwnOutlinedTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

@Composable
fun SearchServerPluginsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var projects by remember { mutableStateOf<List<HangarProject>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedProject by remember { mutableStateOf<HangarProject?>(null) }
    var versions by remember { mutableStateOf<List<HangarVersion>>(emptyList()) }

    fun search() {
        scope.launch {
            loading = true
            error = null
            try {
                projects = HangarPluginRepository.search(query)
                    .result
                    .filter { project ->
                        project.supportedPlatforms.keys.any { it == "PAPER" || it == "VELOCITY" }
                    }
            } catch (e: Exception) {
                error = e.message ?: "Hangar request failed"
            } finally {
                loading = false
            }
        }
    }

    fun openVersions(project: HangarProject) {
        selectedProject = project
        versions = emptyList()
        scope.launch {
            loading = true
            error = null
            try {
                versions = HangarPluginRepository.versions(project).result
            } catch (e: Exception) {
                error = e.message ?: "Hangar versions request failed"
            } finally {
                loading = false
            }
        }
    }

    val jarImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            scope.launch {
                val imported = try {
                    copyImportedJar(context, it)
                } catch (e: Exception) {
                    null
                }
                val message = imported?.absolutePath
                    ?: "Not a recognized local Paper/Velocity plugin JAR"
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(Unit) { search() }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        OwnOutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Search Paper / Velocity plugins") },
            singleLine = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { search() }) { Text("Search") }
            TextButton(onClick = {
                jarImportLauncher.launch(arrayOf("application/java-archive", "application/zip"))
            }) { Text("Import local JAR") }
        }

        if (loading) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator()
            }
        }
        error?.let {
            Text(it)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val displayedVersions = selectedProject?.let { versions } ?: emptyList()
            if (selectedProject != null) {
                item {
                    TextButton(onClick = { selectedProject = null }) { Text("Back to plugin search") }
                }
                items(displayedVersions, key = { it.name }) { version ->
                    VersionCard(context, version)
                }
            } else {
                items(projects, key = { it.id }) { project ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(project.name)
                            Text(
                                project.description,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(project.supportedPlatforms.keys.joinToString())
                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text("${project.stats.downloads} downloads")
                                TextButton(onClick = { openVersions(project) }) { Text("Versions") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionCard(context: Context, version: HangarVersion) {
    val download = version.paperOrVelocityDownload()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(version.name)
            version.channel?.name?.takeIf { it.isNotBlank() }?.let { Text(it) }
            val platformVersions = version.platformDependencies.entries
                .joinToString("; ") { (platform, values) -> "$platform ${values.joinToString()}" }
            if (platformVersions.isNotBlank()) Text(platformVersions)
            download?.let { file ->
                val sha = file.fileInfo.sha256Hash
                if (!sha.isNullOrBlank()) Text("SHA-256 ${sha.take(12)}")
                TextButton(onClick = {
                    downloadJar(context, file.downloadUrl, file.fileInfo.name)
                }) { Text("Download JAR") }
            } ?: Text("No direct JAR download")
        }
    }
}

private fun downloadJar(context: Context, url: String?, fileName: String) {
    if (url.isNullOrBlank()) return
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val request = DownloadManager.Request(Uri.parse(url))
        .setTitle(fileName)
        .setMimeType("application/java-archive")
        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(false)
    manager.enqueue(request)
}

private suspend fun copyImportedJar(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
    val rawName = context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
        } else {
            null
        }
    } ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':').orEmpty()
    val name = rawName
        .takeIf { it.endsWith(".jar", true) }
        ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
        ?: "imported-plugin.jar"
    val directory = File(context.filesDir, "imported_server_plugins").apply { mkdirs() }
    val output = File(directory, name)
    val temporary = File(directory, ".${name}.${java.util.UUID.randomUUID()}.part")
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(temporary).use { outputStream ->
            input.copyTo(outputStream)
        }
    } ?: return@withContext null
    if (!ServerPluginJarVerifier.isValid(temporary)) {
        temporary.delete()
        return@withContext null
    }
    if (output.exists()) output.delete()
    if (!temporary.renameTo(output)) {
        temporary.copyTo(output, overwrite = true)
    }
    temporary.takeIf { it.exists() }?.delete()
    output
}
