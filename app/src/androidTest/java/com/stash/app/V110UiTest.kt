package com.stash.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import com.stash.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Disposable emulators only: like AppWorkflowTest this clears fixtures between scenarios. */
@RunWith(AndroidJUnit4::class)
class V110UiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = (context.applicationContext as StashApplication).repository
    private var fixturesPrepared = false
    @Before fun setup() {
        check(android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.MODEL.contains("sdk")) { "Emulator only" }
        runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.setAutoCleanup(false); repo.preferences.update(AppPreferences()) }
        fixturesPrepared = true
        compose.waitForIdle()
    }
    @After fun cleanup() { if(!fixturesPrepared) return; runBlocking(Dispatchers.IO) {
        repo.dao.all().forEach { ReminderScheduler.cancel(context, it.item.id) }
        repo.database.clearAllTables(); repo.preferences.update(AppPreferences()); repo.setAutoCleanup(false)
    } }
    @Test fun halfHourAppearsInDefaultCreateExtendAndArchiveRestore() {
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("默认有效期").performClick()
        compose.onNode(hasText("30分钟") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(5000) { runBlocking { repo.preferences.flow.first().defaultDuration == HALF_HOUR } }
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithText("正文内容").performTextInput("半小时界面回归")
        compose.onNodeWithTag("editor-list").performScrollToNode(hasText("有效期"))
        compose.onNodeWithText("有效期").performClick()
        compose.onNode(hasText("30分钟") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("保存暂存").performClick()
        compose.waitUntil(5000) { runBlocking { repo.dao.all().size == 1 } }
        compose.onNodeWithText("半小时界面回归").performClick()
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText("延长有效期"))
        compose.onNodeWithText("延长有效期").performClick()
        listOf("30分钟", "1小时", "6小时").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("30分钟").performClick()
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText("归档"))
        compose.onNodeWithText("归档").performClick()
        compose.waitUntil(5000) { runBlocking { repo.dao.all().single().item.status == Storage.ARCHIVED } }
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText("恢复至暂存"))
        compose.onNodeWithText("恢复至暂存").performClick()
        compose.onNodeWithText("30分钟 · 默认").performClick()
        compose.waitUntil(5000) { runBlocking { repo.dao.all().single().item.status == Storage.ACTIVE } }
    }
    @Test fun storageNavigationAndCleanupConsentAreRealControls() {
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithTag("settings-list").performScrollToNode(hasText("回收站自动清理"))
        compose.onNodeWithTag("auto-cleanup-switch").performClick()
        compose.onNodeWithText("同意并开启").performClick()
        compose.waitUntil(5000) { runBlocking { repo.maintenance.snapshot().enabled } }
        compose.onNodeWithTag("settings-list").performScrollToNode(hasText("存储空间"))
        compose.onNodeWithText("存储空间").performClick()
        compose.onNodeWithText("本机占用").assertExists()
        compose.waitUntil(10000) { compose.onAllNodesWithText("暂存附件").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("storage-list").performScrollToNode(hasText("管理回收站"))
        compose.onNodeWithText("管理回收站").performClick()
        compose.onNode(hasText("回收站") and hasClickAction().not()).assertExists()
        compose.onNodeWithText("回收站中的信息将在删除365天后自动永久清除。历史及导入内容受30天保护期约束。").assertExists()
    }
    @Test fun controlledCapacityAlertDismissesAndPersistsSevenDayCooldown() {
        // UI-only injection; byte boundary and storage persistence are tested separately.
        val vm = compose.runOnUiThread { ViewModelProvider(compose.activity)[StashViewModel::class.java] }
        compose.waitUntil(10000) { !vm.storageChecking.value }
        compose.runOnUiThread { vm.storageAlert.value = true }
        compose.onNodeWithText("暂存空间提醒").assertExists()
        compose.onNodeWithText("稍后处理").performClick()
        compose.waitUntil(5000) { !vm.storageAlert.value }
        assertTrue(runBlocking { repo.maintenance.snapshot().nextStorageAlert } > System.currentTimeMillis() + 6 * DAY)
    }
    @Test fun fiveHundredItemsAndLongTextKeepCommonActionsAccessible() {
        val now = System.currentTimeMillis()
        runBlocking(Dispatchers.IO) { repo.database.withTransaction {
            repeat(500) { index -> repo.dao.put(StashItem("load-$index", "性能条目$index", "虚拟化列表测试", ItemType.TEXT, now, now, now + HALF_HOUR)) }
            repo.dao.put(StashItem("long-text", "长文本操作测试", "这是一段用于验证长正文操作位置的测试内容。".repeat(600), ItemType.TEXT, now, now))
        } }
        compose.waitUntil(15000) { runBlocking { repo.dao.all().size == 501 } }
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("长文本操作测试"))
        compose.onNodeWithText("长文本操作测试").performClick()
        compose.onNodeWithText("复制内容").assertIsDisplayed()
        compose.onNodeWithContentDescription("编辑信息").assertIsDisplayed()
    }
}
