package com.stash.app

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import com.stash.app.i18n.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** Host changes the actual emulator window/DPI/font scale before each independent run. */
class V130LayoutTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private val instrument get()=InstrumentationRegistry.getInstrumentation()
    private val context get()=instrument.targetContext
    private val repo get()=(context.applicationContext as StashApplication).repository
    private val vm get()=ViewModelProvider(compose.activity)[StashViewModel::class.java]
    private val args get()=InstrumentationRegistry.getArguments()
    private val case get()=args.getString("case") ?: "default"
    private var prepared=false
    @Before fun prepare() {
        check(android.os.Build.MODEL.contains("sdk",true)) { "Disposable emulator required" }
        runBlocking(Dispatchers.IO) {
            repo.database.clearAllTables();repo.preferences.update(AppPreferences(theme = args.getString("theme") ?: "system"));repo.setAutoCleanup(false)
            repeat(4) { repo.save(EditorDraft(title="Owned adaptive fixture $it",content="Long text remains readable. 信息内容应完整可读，标题会按空间换行。\nAnother line to exercise card height.",duration=7*DAY)) }
            val archived=repo.save(EditorDraft(title="Archive fixture",content="Saved for later",duration=-1));repo.change(listOf(archived),"archive")
            val trashed=repo.save(EditorDraft(title="Trash fixture",content="Restore remains available",duration=-1));repo.change(listOf(trashed),"trash")
        }
        prepared=true
        compose.runOnUiThread { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(args.getString("language") ?: "zh")) }
        compose.waitForIdle()
    }
    @After fun cleanup() { if(prepared) runBlocking(Dispatchers.IO) { repo.database.clearAllTables();repo.setAutoCleanup(false) } }
    private fun text(id:Int)=compose.onNodeWithText(tr(id))
    private fun scroll(tag:String,id:Int) { compose.onNodeWithTag(tag).performScrollToNode(hasText(tr(id))) }
    private fun shot(name:String) {
        compose.waitForIdle();instrument.waitForIdleSync();Thread.sleep(220)
        val folder=File(context.filesDir,"v130-layout/$case").apply { mkdirs() }
        instrument.uiAutomation.takeScreenshot()?.let { bitmap -> File(folder,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle() }
    }
    private fun back() { closeSoftKeyboard();compose.onNodeWithContentDescription(tr(R.string.back_11d024)).performClick() }
    @Test fun majorScreensRemainUsableWithinTheActualWindow() {
        compose.waitUntil(15_000) { vm.items.value.any { it.item.title == "Owned adaptive fixture 0" } }
        Thread.sleep(1000)
        val list=compose.onNodeWithTag("home-list").fetchSemanticsNode().boundsInRoot
        val add=compose.onNodeWithTag("new-item").fetchSemanticsNode().boundsInRoot
        assertTrue("Bottom action must reserve space rather than cover the list",list.bottom<=add.top+1)
        shot("home-top")
        scroll("home-list",R.string.image_be8da6);text(R.string.image_be8da6).assertIsDisplayed()
        val image=text(R.string.image_be8da6).fetchSemanticsNode().boundsInRoot
        val filter=compose.onNodeWithContentDescription(tr(R.string.more_filters_194b82)).fetchSemanticsNode().boundsInRoot
        assertTrue("Type filters must not overlap the filter button",image.right<=filter.left+1)
        shot("filters")
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("Owned adaptive fixture 0"));compose.onNodeWithText("Owned adaptive fixture 0").performClick()
        scroll("detail-list",R.string.copy_content_3aeb16);text(R.string.copy_content_3aeb16).assertIsDisplayed();shot("detail")
        scroll("detail-list",R.string.share_7bbacf);text(R.string.share_7bbacf).assertIsDisplayed();back()
        compose.onNodeWithContentDescription(tr(R.string.search_f04090)).performClick()
        compose.onNode(hasSetTextAction()).performTextInput("fixture");shot("search-keyboard");back()
        compose.onNodeWithTag("new-item").performClick()
        scroll("editor-list",R.string.content_d5db3a);text(R.string.content_d5db3a).performTextInput("A draft retained during adaptive layout testing")
        shot("editor-keyboard");closeSoftKeyboard()
        scroll("editor-list",R.string.extract_text_from_an_image_e7ce3e);text(R.string.extract_text_from_an_image_e7ce3e).assertIsDisplayed()
        scroll("editor-list",R.string.expiry_222460);text(R.string.expiry_222460).performClick()
        text(R.string.custom_date_and_time_490c2f).performClick();shot("calendar")
        text(R.string.cancel_4d0b46).performScrollTo().performClick()
        // Cancelling the calendar returns to the expiry chooser.
        text(R.string.cancel_4d0b46).performScrollTo().performClick();back()
        text(R.string.keep_draft_and_leave_6a93a2).performScrollTo().performClick()
        compose.onNodeWithText(tr(R.string.archive_ddfde7)).performClick();shot("archive")
        compose.onNodeWithText(tr(R.string.trash_64ea87)).performClick();shot("trash")
        compose.onAllNodesWithText(tr(R.string.stash_c4755b)).filter(hasClickAction()).onLast().performClick()
        compose.onNodeWithContentDescription(tr(R.string.settings_7debf9)).performClick();shot("settings")
        scroll("settings-list",R.string.storage_89266e);text(R.string.storage_89266e).performClick();shot("storage")
        scroll("storage-list",R.string.export_a_backup_103592);text(R.string.export_a_backup_103592).assertIsDisplayed();back()
        scroll("settings-list",R.string.about_6d749a);shot("about")
        back()
        compose.runOnUiThread { vm.preferences(vm.prefs.value.copy(theme="dark")) };compose.waitForIdle();shot("home-dark")
        val configuration=context.resources.configuration
        val cutout = if(android.os.Build.VERSION.SDK_INT >= 28) compose.activity.window.decorView.rootWindowInsets?.displayCutout?.safeInsetTop ?: 0 else 0
        File(context.filesDir,"v130-layout/$case/result.json").writeText("{\"passed\":true,\"api\":${android.os.Build.VERSION.SDK_INT},\"widthDp\":${configuration.screenWidthDp},\"heightDp\":${configuration.screenHeightDp},\"fontScale\":${configuration.fontScale},\"cutoutTopPx\":$cutout,\"language\":\"${Strings.locale().language}\"}")
    }
}
