package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import java.io.File

@Composable fun StashThumbnail(file: File, description: String, modifier: Modifier) {
    var loading by remember(file.path) { mutableStateOf(true) }
    var failed by remember(file.path) { mutableStateOf(false) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if(loading) Icon(Icons.Outlined.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(file, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            onSuccess = { loading = false; failed = false }, onError = { loading = false; failed = true })
        if(failed) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.BrokenImage, null); Spacer(Modifier.width(8.dp)); Text(tr(R.string.cannot_read_image_f4d941), style = MaterialTheme.typography.labelSmall)
        }
    }
}
