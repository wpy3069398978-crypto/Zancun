@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package com.stash.app.ui

import com.stash.app.i18n.tr
import com.stash.app.R

import android.app.Activity
import android.net.Uri
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.EaseOutCubic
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
    val haptic = rememberStashHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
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
            if (event.undo.isNotEmpty()) haptic.destructive()
            if (event.text == tr(R.string.copied_e381a5)) haptic.light()
            if(nav.currentDestination?.route == "home") when(event.text) {
                tr(R.string.archived_5cfbea) -> scene.transfer(Storage.ARCHIVED)
                tr(R.string.moved_to_trash_3cb7d2) -> scene.transfer(Storage.TRASHED)
            }
            val result = snackbar.showSnackbar(event.text, actionLabel = if(event.undo.isNotEmpty()) tr(R.string.undo_9fcefd) else null, withDismissAction = true)
            if(result == SnackbarResult.ActionPerformed) vm.undo(event.undo)
        }
        is UiEvent.QuickExpiry -> {
            haptic.light()
            android.widget.Toast.makeText(activity, tr(R.string.expiry_updated_f637dc), android.widget.Toast.LENGTH_SHORT).show()
        }
        is UiEvent.Saved -> {
            keyboard?.hide()
            focus.clearFocus()
            kotlinx.coroutines.withTimeoutOrNull(350L) {
                while (ViewCompat.getRootWindowInsets(activity.window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true) {
                    kotlinx.coroutines.delay(16L)
                }
            }
            haptic.light()
            if(!shared) coroutineScope.launch { snackbar.showSnackbar(tr(R.string.saved_to_stash_175836)) }
            if(shared) activity.finish()
            // A notification can open another item while the keyboard is closing.
            else if (nav.currentDestination?.route == "editor") {
                if(event.editing) nav.navigate("detail/${Uri.encode(event.id)}") { popUpTo("home"); launchSingleTop = true }
                else { vm.homeTab.value = Storage.ACTIVE; nav.popBackStack("home", false); coroutineScope.launch { kotlinx.coroutines.delay(210); scene.transfer("saved") } }
            }
        }
        UiEvent.EditReady -> if(nav.currentDestination?.route != "editor") nav.navigate("editor")
        UiEvent.CloseShare -> { shareError = true }
    } } }
    CompositionLocalProvider(LocalSwipeCoordinator provides remember { SwipeCoordinator() }) {
    StashTheme(prefs.theme) {
        GlassScene(scene, showIntro, overlay = {
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(start = 16.dp, end = 16.dp, bottom = if(entry?.destination?.route == "home") 110.dp else 12.dp)) { data ->
                GlassPanel(Modifier.fillMaxWidth(), strong = true) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(data.visuals.message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        data.visuals.actionLabel?.let { label -> GlassTextButton(onClick = data::performAction) { Text(label) } }
                        GlassTextButton(onClick = data::dismiss) { Text(tr(R.string.close_6c14bd)) }
                    }
                }
            }
        }) {
        Column(Modifier.fillMaxSize()) {
            readError?.let { error -> GlassPanel(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(error, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer)
                    GlassTextButton(onClick = vm::retryRead) { Text(tr(R.string.try_again_e2d53a)) }
                }
            } }
            Box(Modifier.weight(1f)) {
            SharedTransitionLayout {
            CompositionLocalProvider(LocalGlassSharedScope provides this) {
            val motion = LocalGlassMotion.current
            val detailRoute = "detail/{id}"
            NavHost(navController = nav, startDestination = if(shared) "editor" else "home",
                enterTransition = { if (motion && initialState.destination.route != detailRoute) fadeIn(tween(DesignTokens.TRANSITION_MS)) else EnterTransition.None },
                exitTransition = { if (motion) fadeOut(tween(DesignTokens.TRANSITION_MS)) else ExitTransition.None },
                popEnterTransition = { if (motion && initialState.destination.route != detailRoute) fadeIn(tween(DesignTokens.TRANSITION_MS)) else EnterTransition.None },
                popExitTransition = { if (motion && targetState.destination.route != detailRoute) fadeOut(tween(DesignTokens.TRANSITION_MS)) else ExitTransition.None }) {
                composable("home") { GlassRoute { HomeScreen(vm, new = { vm.newDraft(focusBody = true); nav.navigate("editor") }, detail = { nav.navigate("detail/${Uri.encode(it)}") }, search = { nav.navigate("search/${it}") }, settings = { nav.navigate("settings") }, drafts = { nav.navigate("drafts") }) } }
                composable("editor",
                    enterTransition = { if (motion) slideInVertically(tween(DesignTokens.SHEET_ENTER_MS, easing = EaseOutCubic)) { it } else EnterTransition.None },
                    popExitTransition = { if (motion) slideOutVertically(tween(DesignTokens.SHEET_EXIT_MS)) { it } +
                        fadeOut(tween(DesignTokens.SHEET_EXIT_MS)) else ExitTransition.None }
                ) { GlassRoute { EditorScreen(vm) { if(shared) activity.finish() else back() } } }
                composable(detailRoute, arguments = listOf(navArgument("id") { type = NavType.StringType }),
                    enterTransition = { EnterTransition.None },
                    popExitTransition = { if (motion) fadeOut(tween(DesignTokens.TRANSITION_MS)) else ExitTransition.None }
                ) { entry -> GlassRoute { DetailScreen(vm, entry.arguments?.getString("id").orEmpty(), back) } }
                composable("settings") { GlassRoute { SettingsScreen(vm, back) { nav.navigate("storage") } } }
                composable("storage") { GlassRoute { StorageScreen(vm, back, browse = { tab, period -> vm.homeTab.value = tab; vm.homePeriod.value = period; nav.popBackStack("home", false) }, export = { nav.navigate("settings?export=true") }) } }
                composable("settings?export=true") { GlassRoute { SettingsScreen(vm, back, initialExport = true) { nav.navigate("storage") } } }
                composable("search/{scope}") { entry -> GlassRoute { SearchScreen(vm, entry.arguments?.getString("scope") ?: Storage.ACTIVE, back) { nav.navigate("detail/${Uri.encode(it)}") } } }
                composable("drafts") { GlassRoute { DraftsScreen(vm, back) } }
            }
            }
            } }

        }
        OcrCropDialog(vm)
        OcrDialog(vm)
        if(shared && shareError) GlassAlertDialog(onDismissRequest = { activity.finish() }, title = { Text(tr(R.string.nothing_to_save_77e1ac)) },
            text = { Text(tr(R.string.share_text_a_web_link_or_images_again_84d821)) }, confirmButton = { GlassButton(onClick = { activity.finish() }) { Text(tr(R.string.return_to_source_app_56e541)) } })
        // Never interrupt an editor, external share, or an in-progress data operation.
        if(!shared && entry?.destination?.route == "home" && !busy && maintenanceReady && !scene.introActive) {
            if(!maintenance.confirmed) CleanupRuleDialog(onDismiss = { vm.autoCleanup(false) }, onConfirm = { vm.autoCleanup(true) })
            else if(storageAlert) GlassAlertDialog(onDismissRequest = { vm.dismissStorage() }, title = { Text(tr(R.string.storage_reminder_08da71)) },
                text = { Text(tr(R.string.app_data_exceeds_1_gb_review_items_you_no_longer_nee_795bc8)) },
                confirmButton = { GlassTextButton(onClick = { vm.dismissStorage { nav.navigate("storage") } }) { Text(tr(R.string.view_storage_3bf0f4)) } },
                dismissButton = { GlassTextButton(onClick = { vm.dismissStorage() }) { Text(tr(R.string.later_1f55a3)) } })
        }
    }
    }
}
}
