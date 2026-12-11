@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.stash.app.ui

import android.app.Activity
import android.net.Uri
import androidx.compose.animation.SharedTransitionLayout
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
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.stash.app.StashViewModel
import com.stash.app.UiEvent
import com.stash.app.data.Storage
import kotlinx.coroutines.launch

@Composable fun StashApp(vm: StashViewModel, activity: Activity, shared: Boolean, showIntro: Boolean = false) {
    val haptic = LocalHapticFeedback.current
    val scene = rememberGlassScene(showIntro)
    var shareError by remember { mutableStateOf(false) }
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val requested by vm.requestedItem.collectAsStateWithLifecycle()
    val readError by vm.readError.collectAsStateWithLifecycle()
    val maintenance by vm.maintenance.collectAsStateWithLifecycle()
    val maintenanceReady by vm.maintenanceReady.collectAsStateWithLifecycle()
    val storageAlert by vm.storageAlert.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val dark = prefs.theme == "dark" || (prefs.theme == "system" && isSystemInDarkTheme())
    SideEffect { WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark } }
    val back = { if(!nav.popBackStack()) activity.finish() }
    LaunchedEffect(requested) { requested?.let { nav.navigate("detail/${Uri.encode(it)}") { launchSingleTop = true }; vm.requestedItem.value = null } }
    LaunchedEffect(vm) { vm.events.collect { event -> when(event) {
        is UiEvent.Message -> coroutineScope.launch {
            if(nav.currentDestination?.route == "home") when(event.text) {
                "已归档" -> { haptic.performHapticFeedback(HapticFeedbackType.Confirm); scene.transfer(Storage.ARCHIVED) }
                "已移至回收站" -> scene.transfer(Storage.TRASHED)
            }
            val result = snackbar.showSnackbar(event.text, actionLabel = if(event.undo.isNotEmpty()) "撤销" else null, withDismissAction = true)
            if(result == SnackbarResult.ActionPerformed) vm.undo(event.undo)
        }
        is UiEvent.Saved -> {
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            if(!shared) coroutineScope.launch { snackbar.showSnackbar("已暂存") }
            if(shared) activity.finish()
            else if(event.editing) nav.navigate("detail/${Uri.encode(event.id)}") { popUpTo("home"); launchSingleTop = true }
            else { vm.homeTab.value = Storage.ACTIVE; nav.popBackStack("home", false); coroutineScope.launch { kotlinx.coroutines.delay(210); scene.transfer("saved") } }
        }
        UiEvent.EditReady -> if(nav.currentDestination?.route != "editor") nav.navigate("editor")
        UiEvent.CloseShare -> { shareError = true }
    } } }
    StashTheme(prefs.theme) {
        GlassScene(scene, showIntro, overlay = {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = if(entry?.destination?.route == "home") 110.dp else 12.dp)) { data ->
                GlassPanel(Modifier.fillMaxWidth(), strong = true) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(data.visuals.message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        data.visuals.actionLabel?.let { label -> GlassTextButton(onClick = data::performAction) { Text(label) } }
                        GlassTextButton(onClick = data::dismiss) { Text("关闭") }
                    }
                }
            }
        }) {
        Column(Modifier.fillMaxSize()) {
            readError?.let { error -> GlassPanel(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                    GlassTextButton(onClick = vm::retryRead) { Text("重试") }
                }
            } }
            Box(Modifier.weight(1f)) {
            SharedTransitionLayout {
            CompositionLocalProvider(LocalGlassSharedScope provides this) {
            NavHost(navController = nav, startDestination = if(shared) "editor" else "home",
                enterTransition = { fadeIn(tween(100, delayMillis = 100)) }, exitTransition = { fadeOut(tween(60)) }, popEnterTransition = { fadeIn(tween(100, delayMillis = 100)) }, popExitTransition = { fadeOut(tween(60)) }) {
                composable("home") { GlassRoute { HomeScreen(vm, new = { vm.newDraft(); nav.navigate("editor") }, detail = { nav.navigate("detail/${Uri.encode(it)}") }, search = { nav.navigate("search/$it") }, settings = { nav.navigate("settings") }, drafts = { nav.navigate("drafts") }) } }
                composable("editor") { GlassRoute { EditorScreen(vm) { if(shared) activity.finish() else back() } } }
                composable("detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry -> GlassRoute { DetailScreen(vm, entry.arguments?.getString("id").orEmpty(), back) } }
                composable("settings") { GlassRoute { SettingsScreen(vm, back) { nav.navigate("storage") } } }
                composable("storage") { GlassRoute { StorageScreen(vm, back, browse = { tab, period -> vm.homeTab.value = tab; vm.homePeriod.value = period; nav.popBackStack("home", false) }, export = { nav.navigate("settings?export=true") }) } }
                composable("settings?export=true") { GlassRoute { SettingsScreen(vm, back, initialExport = true) { nav.navigate("storage") } } }
                composable("search/{scope}") { entry -> GlassRoute { SearchScreen(vm, entry.arguments?.getString("scope") ?: Storage.ACTIVE, back) { nav.navigate("detail/${Uri.encode(it)}") } } }
                composable("drafts") { GlassRoute { DraftsScreen(vm, back) } }
            }
            }
            } }

        }
        if(shared && shareError) GlassAlertDialog(onDismissRequest = { activity.finish() }, title = { Text("没有可保存的内容") },
            text = { Text("请重新分享文字、网页或图片。") }, confirmButton = { GlassButton(onClick = { activity.finish() }) { Text("返回来源应用") } })
        // Never interrupt an editor, external share, or an in-progress data operation.
        if(!shared && entry?.destination?.route == "home" && !busy && maintenanceReady && !scene.introActive) {
            if(!maintenance.confirmed) CleanupRuleDialog(onDismiss = { vm.autoCleanup(false) }, onConfirm = { vm.autoCleanup(true) })
            else if(storageAlert) GlassAlertDialog(onDismissRequest = { vm.dismissStorage() }, title = { Text("暂存空间提醒") },
                text = { Text("当前应用数据已超过1GB，建议检查不再需要的信息，释放手机存储空间。") },
                confirmButton = { GlassTextButton(onClick = { vm.dismissStorage { nav.navigate("storage") } }) { Text("查看存储空间") } },
                dismissButton = { GlassTextButton(onClick = { vm.dismissStorage() }) { Text("稍后处理") } })
        }
    }
    }
}
