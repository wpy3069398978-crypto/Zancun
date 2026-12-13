package com.stash.app

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AppWorkflowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = (context.applicationContext as StashApplication).repository
    private val fixtures = mutableListOf<File>()
    private var fixturesPrepared = false
    @Before fun clearBefore() { Assume.assumeTrue("Disposable emulator only", android.os.Build.MODEL.contains("sdk", true)); fixturesPrepared = true; runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.preferences.update(AppPreferences()); repo.setAutoCleanup(false) }; compose.waitForIdle() }
    @After fun clearAfter() { if(!fixturesPrepared) return; runBlocking(Dispatchers.IO) { repo.dao.all().forEach { ReminderScheduler.cancel(context, it.item.id) }; repo.database.clearAllTables(); repo.preferences.update(AppPreferences()) }; fixtures.forEach { it.delete() } }
    @Test fun textLifecycleThroughRealScreens() {
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithText("标题（选填）").performTextInput("自动化文字测试")
        compose.onNodeWithText("正文内容").performTextInput("取件码 8-2-6031")
        compose.onNodeWithText("保存暂存").performClick()
        compose.waitUntil(15000) { runBlocking(Dispatchers.IO) { repo.dao.all().size == 1 } }
        compose.onNodeWithText("自动化文字测试").performClick()
        compose.onNodeWithText("复制内容").assertExists()
        clickDetail("归档")
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.all().single().item.status == Storage.ARCHIVED } }
        clickDetail("恢复至暂存")
        compose.onNodeWithText("1天").performClick()
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.all().single().item.status == Storage.ACTIVE } }
        clickDetail("移至回收站")
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.all().single().item.status == Storage.TRASHED } }
        clickDetail("恢复到删除前的位置")
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.all().single().item.status == Storage.ACTIVE } }
    }
    private fun clickDetail(text: String) {
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performClick()
    }
    @Test fun externalTextSharePrefillsAndReturns() {
        val intent = Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "文章说明\nhttps://example.com/article").putExtra(Intent.EXTRA_SUBJECT, "分享链接测试")
        ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
            compose.onNodeWithText("网页链接与说明").assertExists()
            compose.onNodeWithText("保存暂存").performClick()
            compose.waitUntil(15000) { runBlocking(Dispatchers.IO) { repo.dao.all().any { it.item.title == "分享链接测试" } } }
            compose.waitUntil(10000) { scenario.state == androidx.lifecycle.Lifecycle.State.DESTROYED }
        }
        val row = runBlocking(Dispatchers.IO) { repo.dao.all().single() }
        assertEquals(ItemType.LINK, row.item.type)
        assertEquals("文章说明\nhttps://example.com/article", row.item.content)
    }
    @Test fun multipleImagesAreCopiedFromIncomingUris() {
        val uris = ArrayList((1..2).map { index ->
            val file = File(context.filesDir, "images/test-source-${UUID.randomUUID()}.png").apply { parentFile!!.mkdirs() }
            fixtures.add(file)
            file.outputStream().use { Bitmap.createBitmap(20*index, 20, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        })
        val intent = Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/png")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).putExtra(Intent.EXTRA_SUBJECT, "多图分享测试")
            .putExtra(Intent.EXTRA_TEXT, "两张图片说明").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ActivityScenario.launch<ShareActivity>(intent).use {
            compose.waitUntil(15000) { compose.onAllNodesWithContentDescription("已添加的图片").fetchSemanticsNodes().size == 2 }
            compose.onNodeWithText("保存暂存").performClick()
            compose.waitUntil(15000) { runBlocking(Dispatchers.IO) { repo.dao.all().any { it.item.title == "多图分享测试" } } }
        }
        val row = runBlocking(Dispatchers.IO) { repo.dao.all().single() }
        assertEquals(2, row.attachments.size)
        assertEquals("两张图片说明", row.item.content)
        assertTrue(row.attachments.all { repo.files.file(it.localPath).exists() && !it.localPath.contains("test-source") })
    }
    @Test fun draftSurvivesActivityRecreation() {
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithText("正文内容").performTextInput("未保存但不能丢失的内容")
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.drafts().isNotEmpty() } }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("未保存但不能丢失的内容").assertExists()
        assertTrue(runBlocking(Dispatchers.IO) { repo.dao.all().isEmpty() })
    }
    @Test fun searchScopesAndThemeWorkThroughSettings() {
        runBlocking(Dispatchers.IO) {
            repo.save(EditorDraft(title = "Campus在用", content = "CampusParcel", duration = -1))
            val archive = repo.save(EditorDraft(title = "Campus归档", content = "CampusParcel", duration = -1)); repo.change(listOf(archive), "archive")
            val trash = repo.save(EditorDraft(title = "Campus回收", content = "CampusParcel", duration = -1)); repo.change(listOf(trash), "trash")
        }
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNodeWithText("搜索标题、正文、链接或图片说明").performTextInput("CampusParcel")
        compose.waitUntil(10000) { compose.onAllNodesWithText("Campus在用").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Campus归档").assertDoesNotExist()
        compose.onNodeWithText("全部").performClick()
        compose.waitUntil(10000) { compose.onAllNodesWithText("Campus归档").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Campus回收").assertDoesNotExist()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithTag("settings-list").performScrollToNode(hasText("深色模式"))
        compose.onNodeWithText("深色模式").performClick()
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.preferences.flow.first().theme == "dark" } }
        compose.onNodeWithText("深色模式").assertExists()
    }
    @Test fun multiSelectArchivesAllSelectedItems() {
        runBlocking(Dispatchers.IO) {
            repo.save(EditorDraft(title = "自动批量A", content = "内容A", duration = -1))
            repo.save(EditorDraft(title = "自动批量B", content = "内容B", duration = -1))
        }
        compose.onNodeWithText("自动批量A").performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithText("全选").performScrollTo().performClick()
        compose.onNodeWithText("已选 2 条").assertExists()
        compose.onNodeWithTag("batch-archive").performClick()
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.all().all { it.item.status == Storage.ARCHIVED } } }
    }
}
