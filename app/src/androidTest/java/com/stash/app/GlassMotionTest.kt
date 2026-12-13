package com.stash.app

import android.graphics.Bitmap
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import com.stash.app.data.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File
import kotlin.math.abs

/** Owned fixtures on disposable emulators; never select on a personal phone. */
class GlassMotionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = (context.applicationContext as StashApplication).repository
    private var fixturesPrepared = false
    @Before fun setup() {
        check(android.os.Build.MODEL.contains("sdk",true)) { "Emulator only" }
        runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.setAutoCleanup(false); repo.preferences.update(AppPreferences()) }
        fixturesPrepared = true
        compose.waitForIdle()
    }
    @After fun cleanup() {
        if(!fixturesPrepared) return
        compose.mainClock.autoAdvance = true
        runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.preferences.update(AppPreferences()) }
    }
    private fun frame(name: String) {
        val folder = File(context.filesDir,"glass-test-output").apply { mkdirs() }
        compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().let { bitmap ->
            File(folder,"$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        }
    }
    @Test fun cardExpandsAndReturnsToItsOriginalRowWithin240ms() {
        runBlocking(Dispatchers.IO) { repo.save(EditorDraft(title = "玻璃展开试验", content = "从这一张卡片，展开到信息详情。", duration = -1)) }
        compose.waitUntil(10000) { compose.onAllNodesWithText("玻璃展开试验").fetchSemanticsNodes().isNotEmpty() }
        val original = compose.onNode(hasText("玻璃展开试验") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        frame("expand-before")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("玻璃展开试验").performClick()
        var elapsed = 0L
        listOf(0L,32L,64L,96L,128L,160L,208L,240L).forEach { target ->
            if(target > elapsed) compose.mainClock.advanceTimeBy(target-elapsed, ignoreFrameDuration = true)
            frame("expand-${target.toString().padStart(3,'0')}ms")
            elapsed = target
        }
        compose.onNodeWithText("复制内容").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeBy(240, ignoreFrameDuration = true)
        val returned = compose.onNode(hasText("玻璃展开试验") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("Must return to the original row", abs(original.top-returned.top) < 3 && abs(original.left-returned.left) < 3)
        frame("expand-returned")
        File(context.filesDir,"glass-test-output/transition-check.json").writeText("{\"boundsDurationMs\":200,\"checkedAtMs\":240,\"returnTopDeltaPx\":${abs(original.top-returned.top)},\"returnLeftDeltaPx\":${abs(original.left-returned.left)}}")
    }
    @Test fun glassCalendarValidatesTimeAndKeepsTheSelection() {
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithTag("editor-list").performScrollToNode(hasText("有效期"))
        compose.onNodeWithText("有效期").performClick()
        compose.onNodeWithText("自定义日期与时间").performClick()
        compose.onNodeWithText("小时 00–23").performScrollTo().performTextReplacement("25")
        closeSoftKeyboard()
        compose.onNodeWithText("使用此时间").performClick()
        compose.onNodeWithText("请填写有效的小时和分钟").assertExists()
        compose.onNodeWithText("小时 00–23").performScrollTo().performTextReplacement("23")
        compose.onNodeWithText("分钟 00–59").performScrollTo().performTextReplacement("59")
        closeSoftKeyboard()
        compose.onNodeWithText("使用此时间").performClick()
        compose.onNodeWithText("保存暂存").assertExists()
        compose.onNodeWithText("自定义日期与时间").assertDoesNotExist()
    }

    @Test fun dockKeepsOneSelectedTabAcrossSwitches() {
        val archive = compose.onNode(hasContentDescription("归档") and hasClickAction())
        val trash = compose.onNode(hasContentDescription("回收站") and hasClickAction())
        archive.performClick().assertIsSelected()
        trash.performClick().assertIsSelected()
        archive.assertIsNotSelected()
        compose.onNode(hasContentDescription("暂存") and hasClickAction()).performClick().assertIsSelected()
        compose.onNodeWithTag("new-item").assertIsDisplayed()
    }

    @Test fun cardPressShrinksAndRecoversToRest() {
        val id = runBlocking { repo.save(EditorDraft(title = "StashQA-1502 Press", content = "Test only", duration = -1)) }
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("StashQA-1502 Press"))
        val row = compose.onNodeWithTag("swipe-card-$id")
        val content = compose.onNode(hasText("StashQA-1502 Press") and hasClickAction())
        val original = content.fetchSemanticsNode().boundsInRoot.width
        compose.mainClock.autoAdvance = false
        row.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(240)
        val pressed = content.fetchSemanticsNode().boundsInRoot.width
        assertTrue("Press scale $pressed / $original", pressed / original in .967f.. .989f)
        row.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(320)
        assertTrue("Card returns to its resting width", abs(content.fetchSemanticsNode().boundsInRoot.width - original) < 2)
    }

    @Test fun partialSwipeRevealsArchiveAndFlingArchivesWithoutDeleting() {
        val id = runBlocking { repo.save(EditorDraft(title = "StashQA-1503 Swipe", content = "Test only", duration = -1)) }
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("StashQA-1503 Swipe"))
        val row = compose.onNodeWithTag("swipe-card-$id")
        row.performTouchInput { swipe(center.copy(x = width * .93f), center.copy(x = width * .59f), 550) }
        compose.onNodeWithTag("trailing-${id}-2").assertIsDisplayed().assertIsEnabled()
        assertEquals(Storage.ACTIVE, runBlocking { repo.dao.find(id)!!.item.status })
        row.performTouchInput { swipe(center.copy(x = width * .78f), center.copy(x = width * .48f), 65) }
        compose.waitUntil(10_000) { runBlocking { repo.dao.find(id)?.item?.status == Storage.ARCHIVED } }
        assertEquals(1, runBlocking { repo.dao.all().size })
    }

    @Test fun newEditorFocusesBodyAndTwoSaveRequestsPersistOnlyOnce() {
        val vm = ViewModelProvider(compose.activity)[StashViewModel::class.java]
        compose.onNodeWithTag("new-item").performClick()
        compose.onNodeWithTag("editor-body").assertIsFocused()
        compose.onNodeWithTag("editor-body").performTextInput("StashQA-1504 focused body")
        compose.onNodeWithTag("editor-body").performImeAction()
        compose.onNodeWithTag("editor-body").assertIsNotFocused()
        compose.runOnUiThread { vm.save(); vm.save() }
        compose.waitUntil(10_000) { runBlocking { repo.dao.all().size == 1 } }
        compose.onNodeWithTag("new-item").assertIsDisplayed()
        assertEquals("StashQA-1504 focused body", runBlocking { repo.dao.all().single().item.content })
    }

    @Test fun copyingShowsAndClearsTheSuccessStateWithoutOpeningTheCard() {
        runBlocking { repo.save(EditorDraft(title = "StashQA-1505 Copy", content = "取件码 482913", duration = -1)) }
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("StashQA-1505 Copy"))
        val button = compose.onNodeWithTag("card-copy-key")
        val copied = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "已复制取件码")
        button.performClick().assert(copied)
        compose.onNodeWithTag("new-item").assertIsDisplayed()
        compose.waitUntil(4_000) { compose.onAllNodes(copied).fetchSemanticsNodes().isEmpty() }
    }
    @Test fun emptyExternalShareShowsGlassErrorAndReturns() {
        val intent = Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
        ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
            compose.onNodeWithText("没有可保存的内容").assertExists()
            compose.onNodeWithText("返回来源应用").performClick()
            compose.waitUntil(5000) { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
        assertTrue(runBlocking { repo.dao.all().isEmpty() && repo.dao.drafts().isEmpty() })
    }
}
