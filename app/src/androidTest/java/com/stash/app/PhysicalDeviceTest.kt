package com.stash.app

import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.os.ParcelFileDescriptor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.stash.app.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Safe to select on a personal phone: never clears the database or uninstalls the app. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class PhysicalDeviceTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = (context.applicationContext as StashApplication).repository
    private val prefix = "真机测试-${UUID.randomUUID().toString().take(8)}-"
    private var baselineIds = emptySet<String>()
    private lateinit var originalPreferences: AppPreferences
    private val media = mutableListOf<Uri>()
    private var changedTheme = false

    @Before fun rememberExistingData() {
        Assume.assumeTrue("Select explicitly with -e physicalDevice true", InstrumentationRegistry.getArguments().getString("physicalDevice") == "true")
        runBlocking(Dispatchers.IO) {
            baselineIds = repo.dao.all().map { it.item.id }.toSet()
            originalPreferences = repo.preferences.flow.first()
        }
        launchMain(true)
    }

    @After fun removeOnlyOwnedFixtures() = runBlocking(Dispatchers.IO) {
        if(!::originalPreferences.isInitialized) return@runBlocking
        repo.mutex.withLock {
            val owned = repo.dao.all().filter { it.item.title.startsWith(prefix) || it.item.content.startsWith(prefix) }
            val drafts = repo.dao.drafts().map { it to EditorDraft.fromJson(JSONObject(it.json)) }
                .filter { it.second.title.startsWith(prefix) || it.second.content.startsWith(prefix) }
            val images = owned.flatMap { it.attachments.map { a -> a.localPath } } + drafts.flatMap { it.second.images.map { image -> image.path } }
            owned.forEach { repo.dao.delete(it.item.id); ReminderScheduler.cancel(context, it.item.id) }
            drafts.forEach { repo.dao.deleteDraft(it.first.id) }
            val references = repo.dao.all().flatMap { it.attachments.map { a -> a.localPath } }.toSet() +
                repo.dao.drafts().flatMap { EditorDraft.fromJson(JSONObject(it.json)).images.map { image -> image.path } }.toSet()
            images.distinct().filterNot { it in references }.forEach { repo.files.file(it).delete() }
            assertTrue("Existing records must remain", repo.dao.all().map { it.item.id }.toSet().containsAll(baselineIds))
        }
        media.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
        if(changedTheme) repo.preferences.update(repo.preferences.flow.first().copy(theme = originalPreferences.theme))
    }

    private fun item(title: String): ItemWithAttachments? = runBlocking(Dispatchers.IO) { repo.dao.all().firstOrNull { it.item.title == title } }
    private fun awaitItem(title: String): ItemWithAttachments {
        compose.waitUntil(15000) { item(title) != null }
        return item(title)!!
    }
    private fun currentMain(): MainActivity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
        .filterIsInstance<MainActivity>().first { it.javaClass == MainActivity::class.java }
    private fun waitForMain() {
        compose.waitUntil(15000) { compose.runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it.javaClass == MainActivity::class.java }
        } }
        compose.waitForIdle()
    }
    private fun launchMain(resetTask: Boolean) {
        val command = "am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n com.stash.app/.MainActivity -f " + if(resetTask) "0x10008000" else "0x14000000"
        val descriptor = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        ParcelFileDescriptor.AutoCloseInputStream(descriptor).bufferedReader().use { assertFalse(it.readText().contains("Error:")) }
        waitForMain()
    }
    private fun recreateMain() {
        val previous = compose.runOnUiThread { currentMain().also { it.recreate() } }
        compose.waitUntil(15000) { compose.runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it.javaClass == MainActivity::class.java && it !== previous }
        } }
        compose.waitForIdle()
    }
    private fun startShare(intent: Intent) {
        compose.runOnUiThread { currentMain().startActivity(intent) }
        compose.waitUntil(15000) { compose.runOnUiThread {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it is ShareActivity }
        } }
        compose.waitForIdle()
    }
    private fun open(id: String) {
        compose.runOnUiThread { val activity = currentMain(); activity.startActivity(Intent(activity, MainActivity::class.java)
            .putExtra("itemId", id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
        compose.waitUntil(10000) { compose.onAllNodesWithTag("detail-list").fetchSemanticsNodes().isNotEmpty() }
    }
    private fun detailClick(label: String) {
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText(label))
        compose.onNodeWithText(label).performClick()
    }
    private fun screenshot(name: String, dialog: Boolean = false) {
        val folder = File(context.filesDir, "device-test-output").apply { mkdirs() }
        val node = if(dialog) compose.onNode(isDialog()) else compose.onAllNodes(isRoot()).onLast()
        val bitmap = node.captureToImage().asAndroidBitmap()
        File(folder, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun textCopyPinExpiryArchiveRestoreAndDelete() {
        val title = prefix + "文字"
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithText("标题（选填）").performTextInput(title)
        compose.onNodeWithText("正文内容").performTextInput(prefix + "取件码 8-2-6031")
        compose.onNodeWithText("保存暂存").performClick()
        val saved = awaitItem(title)
        open(saved.item.id)
        compose.onNodeWithText("复制内容").performClick()
        compose.runOnIdle {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            assertEquals(prefix + "取件码 8-2-6031", clipboard.primaryClip!!.getItemAt(0).text.toString())
        }
        compose.onNodeWithContentDescription("更多操作").performClick()
        compose.onNodeWithText("置顶").performClick()
        compose.waitUntil(10000) { item(title)?.item?.isPinned == true }
        val previousExpiry = item(title)!!.item.expiresAt!!
        detailClick("延长有效期"); compose.onNodeWithText("3天").performClick()
        compose.waitUntil(10000) { item(title)?.item?.expiresAt == previousExpiry + 3*DAY }
        screenshot("phone-text-detail.png")
        detailClick("归档")
        compose.waitUntil(10000) { item(title)?.item?.status == Storage.ARCHIVED }
        detailClick("恢复至暂存"); compose.onNodeWithText("1天").performClick()
        compose.waitUntil(10000) { item(title)?.item?.status == Storage.ACTIVE }
        detailClick("移至回收站")
        compose.waitUntil(10000) { item(title)?.item?.status == Storage.TRASHED }
        detailClick("恢复到删除前的位置")
        compose.waitUntil(10000) { item(title)?.item?.status == Storage.ACTIVE }
        detailClick("移至回收站")
        compose.waitUntil(10000) { item(title)?.item?.status == Storage.TRASHED }
        detailClick("永久删除")
        compose.onAllNodesWithText("永久删除").onLast().performClick()
        compose.waitUntil(10000) { item(title) == null }
    }

    @Test fun linkShareSearchAndActivityRecreation() {
        val title = prefix + "链接"
        val content = prefix + "文章说明\nhttps://example.com/stash-device-test"
        val intent = Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, content)
        startShare(intent)
        compose.onNodeWithText("网页链接与说明").assertExists()
        compose.onNodeWithText("保存暂存").performClick()
        awaitItem(title); waitForMain()
        recreateMain()
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNodeWithText("搜索标题、正文、链接或图片说明").performTextInput(title)
        compose.waitUntil(10000) { compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        val row = item(title)!!
        assertEquals(ItemType.LINK, row.item.type); assertEquals(content, row.item.content)
        open(row.item.id)
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText("打开链接"))
        compose.onNodeWithText("打开链接").assertExists()
        screenshot("phone-link-detail.png")
    }

    @Test fun multiImagePrivateCopyFullscreenAndPinchZoom() {
        val title = prefix + "图片"
        val uris = (0..1).map { index ->
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "StashDeviceTest-${UUID.randomUUID()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StashDeviceTest")
            })!!
            media.add(uri)
            val bitmap = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); val paint = Paint()
            for(y in 0 until 8) for(x in 0 until 8) {
                paint.color = if((x+y+index)%2 == 0) Color.LTGRAY else Color.rgb(35,45,65)
                canvas.drawRect(x*30f, y*20f, (x+1)*30f, (y+1)*20f, paint)
            }
            context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle(); uri
        }
        val intent = Intent(context, ShareActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/png")
            .putExtra(Intent.EXTRA_SUBJECT, title).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            .apply { clipData = ClipData.newRawUri("测试图片", uris[0]).apply { addItem(ClipData.Item(uris[1])) } }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startShare(intent)
        compose.waitUntil(15000) { runBlocking(Dispatchers.IO) { repo.dao.drafts().any { val d = EditorDraft.fromJson(JSONObject(it.json)); d.title == title && d.images.size == 2 && !d.partialFailure } } }
        compose.onNodeWithText("保存暂存").performClick(); awaitItem(title); waitForMain()
        uris.forEach { context.contentResolver.delete(it, null, null) }
        val row = item(title)!!; assertEquals(2, row.attachments.size)
        assertTrue(row.attachments.all { repo.files.file(it.localPath).isFile })
        open(row.item.id)
        compose.onNodeWithTag("detail-list").performScrollToNode(hasContentDescription("图片1，点击全屏预览"))
        compose.onNodeWithContentDescription("图片1，点击全屏预览").performClick()
        val image = compose.onNodeWithContentDescription("全屏图片1，可双指缩放")
        compose.waitUntil(15000) { val pixels = image.captureToImage().toPixelMap(); pixels[pixels.width/2, pixels.height/2].red > .05f }
        val before = image.captureToImage().toPixelMap()
        screenshot("phone-image-fit.png", dialog = true)
        image.performTouchInput { pinch(Offset(center.x-70, center.y), Offset(center.x+70, center.y), Offset(center.x-250, center.y), Offset(center.x+250, center.y), 300) }
        compose.waitForIdle()
        val after = image.captureToImage().toPixelMap()
        var differences = 0
        if(before.width == after.width && before.height == after.height) {
            for(y in 1 until 20) for(x in 1 until 20) if(before[x*before.width/20,y*before.height/20] != after[x*after.width/20,y*after.height/20]) differences++
        }
        assertTrue("Pinch must visibly scale the image", before.width != after.width || before.height != after.height || differences > 20)
        File(context.filesDir, "device-test-output/image-zoom-result.json").writeText(JSONObject().apply {
            put("sampledPixelDifferences", differences); put("originalMediaDeleted", true)
            put("beforeWidth", before.width); put("beforeHeight", before.height)
            put("afterWidth", after.width); put("afterHeight", after.height); put("passed", true)
        }.toString(2))
        screenshot("phone-image-zoomed.png", dialog = true)
        compose.onNodeWithContentDescription("缩小图片").performClick()
        compose.onNodeWithContentDescription("复位图片").performClick()
        compose.waitForIdle()
        val resetPixels = image.captureToImage().toPixelMap()
        var matches = 0
        for(y in 1 until 20) for(x in 1 until 20) if(before[x*before.width/20,y*before.height/20] == resetPixels[x*resetPixels.width/20,y*resetPixels.height/20]) matches++
        assertTrue("Reset button must restore the fitted image", matches > 340)
        screenshot("phone-image-reset.png", dialog = true)
        compose.onNodeWithContentDescription("关闭预览").performClick()
    }

    @Test fun draftRecoveryAndThemeWithoutResettingPreferences() {
        val text = prefix + "草稿"
        compose.onNodeWithContentDescription("新建暂存").performClick()
        compose.onNodeWithText("正文内容").performTextInput(text)
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.dao.drafts().any { EditorDraft.fromJson(JSONObject(it.json)).content == text } } }
        recreateMain()
        compose.onNodeWithText(text).assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("保留草稿并离开").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        val target = if(originalPreferences.theme == "dark") "light" else "dark"
        val label = if(target == "dark") "深色模式" else "浅色模式"
        changedTheme = true
        compose.onNodeWithText(label).performScrollTo().performClick()
        compose.waitUntil(10000) { runBlocking(Dispatchers.IO) { repo.preferences.flow.first().theme == target } }
        screenshot("phone-theme-settings.png")
    }

    @Test fun realWorkManagerNotificationAndDetailTarget() {
        assertTrue("Notification permission must be enabled on the phone", ReminderScheduler.permitted(context))
        val title = prefix + "到期提醒"
        val expiry = System.currentTimeMillis() + 15_000
        val id = runBlocking(Dispatchers.IO) { repo.save(EditorDraft(title = title, content = prefix + "提醒测试", duration = 0, customExpiresAt = expiry, reminder = true)) }
        compose.runOnUiThread { currentMain().startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }
        compose.waitUntil(90_000) { item(title)?.item?.notifiedAt != null }
        val manager = context.getSystemService(NotificationManager::class.java)
        compose.waitUntil(15_000) { manager.activeNotifications.any { it.id == id.hashCode() } }
        val notification = manager.activeNotifications.single { it.id == id.hashCode() }.notification
        File(context.filesDir, "device-test-output").apply { mkdirs() }.resolve("notification-timing.json").writeText(JSONObject().apply {
            put("expiresAt", expiry); put("workerNotifiedAt", item(title)!!.item.notifiedAt)
            put("observedAt", System.currentTimeMillis()); put("lateByMillis", System.currentTimeMillis() - expiry)
            put("shortBackgroundCheck", true); put("permissionAllowed", ReminderScheduler.permitted(context))
        }.toString(2))
        assertEquals(if(originalPreferences.showNotificationTitle) "「$title」已到期，点击查看" else "有一条暂存已到期，点击查看", notification.extras.getString("android.text"))
        launchMain(false)
        notification.contentIntent.send()
        compose.waitUntil(10000) { compose.onAllNodesWithTag("detail-list").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(title).assertExists()
        screenshot("phone-expired-detail.png")
    }
}
