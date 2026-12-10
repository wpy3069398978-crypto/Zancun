package com.stash.app.ui

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.stash.app.StashViewModel
import com.stash.app.UiEvent
import com.stash.app.data.Storage
import kotlinx.coroutines.launch

@Composable fun StashApp(vm: StashViewModel, activity: Activity, shared: Boolean) {
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val requested by vm.requestedItem.collectAsStateWithLifecycle()
    val readError by vm.readError.collectAsStateWithLifecycle()
    val dark = prefs.theme == "dark" || (prefs.theme == "system" && isSystemInDarkTheme())
    SideEffect { WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    val back = { if(!nav.popBackStack()) activity.finish() }
    LaunchedEffect(requested) { requested?.let { nav.navigate("detail/${Uri.encode(it)}") { launchSingleTop = true }; vm.requestedItem.value = null } }
    LaunchedEffect(vm) { vm.events.collect { event -> when(event) {
        is UiEvent.Message -> coroutineScope.launch {
            val result = snackbar.showSnackbar(event.text, actionLabel = if(event.undo.isNotEmpty()) "撤销" else null, withDismissAction = true)
            if(result == SnackbarResult.ActionPerformed) vm.undo(event.undo)
        }
        is UiEvent.Saved -> {
            Toast.makeText(activity, "已暂存", Toast.LENGTH_SHORT).show()
            if(shared) activity.finish()
            else if(event.editing) nav.navigate("detail/${Uri.encode(event.id)}") { popUpTo("home"); launchSingleTop = true }
            else { vm.homeTab.value = Storage.ACTIVE; nav.popBackStack("home", false) }
        }
        UiEvent.EditReady -> if(nav.currentDestination?.route != "editor") nav.navigate("editor")
        UiEvent.CloseShare -> { Toast.makeText(activity, "没有可保存的分享内容", Toast.LENGTH_SHORT).show(); activity.finish() }
    } } }
    StashTheme(prefs.theme) {
        Column(Modifier.fillMaxSize()) {
            readError?.let { error -> Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = vm::retryRead) { Text("重试") }
                }
            } }
            Box(Modifier.weight(1f)) {
            NavHost(navController = nav, startDestination = if(shared) "editor" else "home",
                enterTransition = { fadeIn(tween(180)) }, exitTransition = { fadeOut(tween(180)) }, popEnterTransition = { fadeIn(tween(180)) }, popExitTransition = { fadeOut(tween(180)) }) {
                composable("home") { HomeScreen(vm, new = { vm.newDraft(); nav.navigate("editor") }, detail = { nav.navigate("detail/${Uri.encode(it)}") }, search = { nav.navigate("search/$it") }, settings = { nav.navigate("settings") }, drafts = { nav.navigate("drafts") }) }
                composable("editor") { EditorScreen(vm) { if(shared) activity.finish() else back() } }
                composable("detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry -> DetailScreen(vm, entry.arguments?.getString("id").orEmpty(), back) }
                composable("settings") { SettingsScreen(vm, back) }
                composable("search/{scope}") { entry -> SearchScreen(vm, entry.arguments?.getString("scope") ?: Storage.ACTIVE, back) { nav.navigate("detail/${Uri.encode(it)}") } }
                composable("drafts") { DraftsScreen(vm, back) }
            }
            }
            SnackbarHost(snackbar, if(snackbar.currentSnackbarData != null) Modifier.navigationBarsPadding().imePadding() else Modifier)
        }
    }
}
