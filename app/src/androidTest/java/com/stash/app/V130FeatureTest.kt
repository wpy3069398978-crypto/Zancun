package com.stash.app

import android.content.pm.PackageManager
import android.graphics.*
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.platform.app.InstrumentationRegistry
import com.stash.app.data.*
import com.stash.app.i18n.Strings
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import java.io.File

/** Real bundled recognition, UI application, language recreation and pointer gestures. Emulator only. */
class V130FeatureTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = (context.applicationContext as StashApplication).repository
    private val vm get() = ViewModelProvider(compose.activity)[StashViewModel::class.java]
    private var prepared = false
    @Before fun setup() {
        check(android.os.Build.MODEL.contains("sdk", true)) { "Disposable emulator only" }
        runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.preferences.update(AppPreferences()); repo.setAutoCleanup(false) }
        compose.runOnUiThread { androidx.appcompat.app.AppCompatDelegate.setApplicationLocales(androidx.core.os.LocaleListCompat.forLanguageTags("zh")) }
        prepared = true; compose.waitForIdle()
    }
    @After fun cleanup() {
        if(!prepared) return
        compose.runOnUiThread { vm.cancelOcr() }
        runBlocking(Dispatchers.IO) { repo.database.clearAllTables(); repo.preferences.update(AppPreferences()); repo.setAutoCleanup(false) }
    }
    private fun fixture(name: String = "ocr-v130.png", long: Boolean = false, blank: Boolean = false,
        lines: List<String>? = null): File {
        val bitmap = Bitmap.createBitmap(1200, if(long) 6200 else 760, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 64f; typeface = ResourcesCompat.getFont(context, R.font.noto_sans_sc) }
        if (lines != null) {
            lines.forEachIndexed { index, line -> canvas.drawText(line, 70f, 140f + index * 120f, paint) }
        } else if(!blank) {
            canvas.drawText("取件码 A8-6031", 70f, 140f, paint)
            canvas.drawText("Pickup Code A8-6031", 70f, 260f, paint)
            canvas.drawText("https://example.com/stash", 70f, 380f, paint.apply { textSize = 60f;typeface = Typeface.MONOSPACE })
            if(long) canvas.drawText("END STASH 98765", 70f, 6000f, paint)
        }
        val file = File(context.filesDir, name)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) };bitmap.recycle()
        return file
    }
    private fun recognize(file: File) = runBlocking { withTimeout(90_000) { OcrEngine(context).recognize(Uri.fromFile(file)) { _, _ -> } } }
    private fun waitForOcr() { compose.waitUntil(90_000) { vm.ocr.value?.running == false }; assertNull(vm.ocr.value?.error) }
    private fun evidence(name: String, body: String) { File(context.filesDir,"v130-test-output").apply { mkdirs() }.resolve(name).writeText(body) }

    @Test fun bundledOcrReadsChineseEnglishUrlsAndLongScreenshots() {
        val permissions = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse(permissions.contains("android.permission.INTERNET"))
        val text = recognize(fixture())
        assertTrue(text, text.contains("取件码"));assertTrue(text, text.contains("A8-6031"));assertTrue(text, text.contains("Pickup"))
        assertTrue(text, text.replace(" ", "").contains("example.com/stash"))
        val long = recognize(fixture("ocr-long.png", long = true))
        assertTrue(long, long.contains("Pickup Code"));assertTrue(long, long.contains("98765"))
        assertTrue(long.indexOf("Pickup Code") < long.indexOf("98765"))
        evidence("ocr-output.txt", text + "\n\nLONG SCREENSHOT:\n" + long)
    }
    @Test fun exifRotationAndInvalidImagesAreHandled() {
        val original = fixture()
        val bitmap = BitmapFactory.decodeFile(original.path)
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(-90f) }, true)
        val file = File(context.filesDir,"ocr-rotated.jpg")
        file.outputStream().use { rotated.compress(Bitmap.CompressFormat.JPEG, 96, it) };bitmap.recycle();rotated.recycle()
        ExifInterface(file).apply { setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString());saveAttributes() }
        assertTrue(recognize(file).contains("A8-6031"))
        listOf(fixture("ocr-blank.png", blank = true), File(context.filesDir,"ocr-bad.png").apply { writeText("not an image") }).forEach { input ->
            val failure = runCatching { recognize(input) }.exceptionOrNull()
            assertTrue("A clear, recoverable error is required", failure is UserError)
        }
    }
    @Test fun ocrVerificationAndDateSamplesStaySeparate() {
        val sms = recognize(fixture("v140-verification.png", lines = listOf("验证码 827163", "5分钟内有效")))
        assertEquals(listOf(FieldType.VERIFY_CODE to "827163"), SmartExtract.extract(sms).map { it.type to it.value })
        val date = recognize(fixture("v140-date.png", lines = listOf("2026-12-13")))
        assertEquals(listOf(FieldType.DATE_TIME to "2026-12-13"), SmartExtract.extract(date).map { it.type to it.value })
    }
    @Test fun reviewedOcrSavesEditedCodeAndCopiesFromListAndDetail() {
        compose.onNodeWithTag("new-item").performClick()
        compose.onNodeWithTag("editor-list").performScrollToNode(hasText("从图片识别文字"))
        compose.onNodeWithText("从图片识别文字").assertIsDisplayed()
        compose.runOnUiThread {
            vm.updateDraft(vm.editor.value!!.copy(title = "Existing title", content = "Original body"))
            vm.recognizeImage(Uri.fromFile(fixture()))
        }
        waitForOcr()
        assertTrue(runBlocking { repo.dao.all().isEmpty() })
        compose.onNodeWithText("A8-6031").performClick()
        compose.onNodeWithTag("ocr-field-value").performTextReplacement("A8-6032")
        closeSoftKeyboard()
        compose.onNodeWithText("完成").performClick()
        compose.onNodeWithTag("ocr-apply").performClick()
        compose.waitUntil(10_000) { runBlocking { repo.dao.all().size == 1 } }
        val row = runBlocking { repo.dao.all().single() }
        assertEquals("Existing title", row.item.title)
        assertTrue(row.item.content.startsWith("Original body\n\n"))
        assertEquals("A8-6032", row.extractedFields.minBy { it.position }.value)
        assertTrue(row.extractedFields.minBy { it.position }.sourceText.contains("A8-6031"))
        assertTrue(runBlocking { repo.dao.drafts().isEmpty() })
        fun assertClipboard() = compose.runOnIdle {
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            assertEquals("A8-6032", clipboard.primaryClip!!.getItemAt(0).text.toString())
        }
        compose.onNodeWithTag("card-copy-key").performClick()
        assertClipboard()
        compose.onNodeWithTag("new-item").assertIsDisplayed()
        compose.onNodeWithText("Existing title").performClick()
        compose.onAllNodesWithTag("detail-copy-key")[0].performClick()
        assertClipboard()
        compose.onNodeWithText("原文（全文）").assertExists()
    }

    @Test fun cancellingOcrOfAnEmptyEditorCreatesNoDraftOrItem() {
        compose.onNodeWithTag("new-item").performClick()
        compose.runOnUiThread { vm.recognizeImage(Uri.fromFile(fixture())) }
        waitForOcr()
        compose.onNodeWithText("取消").performClick()
        assertTrue(runBlocking { repo.dao.all().isEmpty() && repo.dao.drafts().isEmpty() })
    }

    @Test fun swipingAwayAnOcrFieldPersistsTheRemoval() {
        compose.onNodeWithTag("new-item").performClick()
        compose.runOnUiThread {
            vm.recognizeImage(Uri.fromFile(fixture("v140-remove.png", lines = listOf("取件码 482913"))))
        }
        waitForOcr()
        compose.onNodeWithTag("ocr-field-row-0").performTouchInput { swipeLeft() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("ocr-field-row-0").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("ocr-apply").performClick()
        compose.waitUntil(10_000) { runBlocking { repo.dao.all().size == 1 } }
        val row = runBlocking { repo.dao.all().single() }
        assertTrue(row.item.content.contains("482913"))
        assertTrue(row.extractedFields.isEmpty())
        assertFalse(runBlocking { repo.extractSavedFields(row.item.id) })
    }

    @Test fun cancellingRecognitionDoesNotApplyLateResultsOrLoseTheDraft() {
        compose.onNodeWithTag("new-item").performClick()
        compose.runOnUiThread { vm.updateDraft(vm.editor.value!!.copy(title="Keep this title",content="Original content")) }
        val original=vm.editor.value!!
        val long=fixture("cancel-long.png",long=true)
        compose.runOnUiThread { vm.recognizeImage(Uri.fromFile(long)) }
        Thread.sleep(100)
        compose.runOnUiThread { vm.cancelOcr() }
        Thread.sleep(600)
        assertNull(vm.ocr.value);assertEquals(original,vm.editor.value)
        compose.runOnUiThread { vm.recognizeImage(Uri.fromFile(fixture())) };waitForOcr()
        assertTrue(vm.ocr.value!!.result!!.contains("A8-6031"));assertEquals(original,vm.editor.value)
        compose.runOnUiThread { vm.cancelOcr() }
    }
    @Test fun imageDetailSavesANewTextItemAndPreservesTheImageRecord() {
        val original = fixture()
        val image = File(context.filesDir, "images/ocr-source-v130.png").apply { parentFile!!.mkdirs(); original.copyTo(this, true) }
        val id = runBlocking { repo.save(EditorDraft(title = "Original image", type = ItemType.IMAGE,
            images = listOf(DraftImage("images/${image.name}", "image/png", image.length())), duration = -1)) }
        val before = runBlocking { repo.dao.find(id)!! }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Original image").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Original image").performClick()
        compose.onNodeWithTag("detail-list").performScrollToNode(hasText("识别图片文字"))
        compose.onNodeWithText("识别图片文字").performClick()
        compose.onNodeWithTag("ocr-scan-full").performClick()
        waitForOcr()
        compose.onNodeWithTag("ocr-apply").performClick()
        compose.waitUntil(10_000) { runBlocking { repo.dao.all().size == 2 } }
        val recognized = runBlocking { repo.dao.all().single { it.item.id != id } }
        assertEquals(ItemType.TEXT, recognized.item.type)
        assertEquals("取件码 A8-6031", recognized.item.title)
        assertTrue(recognized.attachments.isEmpty())
        assertEquals(before, runBlocking { repo.dao.find(id) })
        assertTrue(image.isFile)
    }

    @Test fun cropOcrReadsOnlyTheSelectedPixelsOnUprightAndExifRotatedImages() {
        val sample = fixture("p1-crop.png", lines = listOf("取件码 482913", "验证码 827163"))
        val original = BitmapFactory.decodeFile(sample.path)
        val rotated = Bitmap.createBitmap(original, 0, 0, original.width, original.height, Matrix().apply { postRotate(-90f) }, true)
        val rotatedFile = File(context.filesDir, "p1-crop-rotated.jpg")
        rotatedFile.outputStream().use { rotated.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        original.recycle(); rotated.recycle()
        ExifInterface(rotatedFile).apply { setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString()); saveAttributes() }
        for (file in listOf(sample, rotatedFile)) {
            val text = runBlocking { OcrEngine(context).recognize(Uri.fromFile(file), OcrRegion(0f, 0f, .8f, .24f)) { _, _ -> } }
            assertTrue(text, text.contains("482913"))
            assertFalse(text, text.contains("827163"))
        }
    }

    @Test fun searchShowsHighlightedMatchFromStoredFieldOnly() {
        val title = "StashQA-1407-Search"
        val fields = listOf(
            ExtractedField(FieldType.PICKUP_CODE, "129999", FieldConfidence.HIGH, "Synthetic source"),
            ExtractedField(FieldType.PICKUP_CODE, "482913", FieldConfidence.HIGH, "Synthetic source")
        )
        runBlocking { repo.save(EditorDraft(title = title, content = "No code in original notes"), reviewed = fields) }
        compose.onNodeWithContentDescription("搜索").performClick()
        compose.onNodeWithTag("stash-search-input").performTextInput("4829")
        closeSoftKeyboard()
        compose.onNodeWithText(title).assertIsDisplayed()
        val value = compose.onNodeWithText("取件码 · 482913", useUnmergedTree = true).fetchSemanticsNode()
        val annotated = value.config[androidx.compose.ui.semantics.SemanticsProperties.Text].single()
        assertTrue(annotated.spanStyles.any { annotated.text.substring(it.start, it.end) == "4829" })
    }

    @Test fun languageSwitchRetainsContentAndDraftAndUsesEnglishPlurals() {
        val id=runBlocking { repo.save(EditorDraft(title="用户原文",content="Original user text",duration=-1)) }
        compose.runOnUiThread { vm.newDraft();vm.updateDraft(vm.editor.value!!.copy(title="Draft title",content="未保存的原文")) }
        val draft=vm.editor.value!!
        compose.onNodeWithContentDescription("设置").performClick();compose.onNodeWithText("语言 Language").performClick();compose.onNodeWithText("English").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("General").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("en",Strings.locale().language)
        val now=System.currentTimeMillis()
        assertEquals("1 minute left",TimePolicy.remaining(now+60_000,now))
        assertEquals("2 days left",TimePolicy.remaining(System.currentTimeMillis()+DAY+1000,System.currentTimeMillis()))
        assertEquals("用户原文",runBlocking { repo.dao.find(id)!!.item.title });assertEquals(draft.id,vm.editor.value!!.id);assertEquals(draft.content,vm.editor.value!!.content)
        compose.onNodeWithText("Language").performClick();compose.onNodeWithText("简体中文").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("通用").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("zh",Strings.locale().language)
        assertEquals("剩余30分钟",TimePolicy.remaining(System.currentTimeMillis()+HALF_HOUR,System.currentTimeMillis()))
    }
    @Test fun trailingActionsFollowTheFingerAndNeverDeleteOnFullSwipe() {
        val ids=runBlocking { (1..2).map { repo.save(EditorDraft(title="Swipe $it",content="Owned swipe fixture",duration=-1)) } }
        fun card(name:String)=compose.onNode(hasText(name) and hasClickAction())
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Swipe 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("home-list").performScrollToNode(hasText("Swipe 1"))
        compose.onNodeWithTag("swipe-card-${ids[0]}").performTouchInput { swipe(centerRight.copy(x=width*.9f),centerRight.copy(x=width*.56f),600) }
        compose.onNodeWithTag("trailing-${ids[0]}-2").assertIsDisplayed()
        compose.onNodeWithTag("swipe-card-${ids[0]}").performTouchInput { swipe(center.copy(x=width*.8f),center.copy(x=width*.05f),400) }
        compose.waitUntil(10_000) { runBlocking { repo.dao.find(ids[0])!!.item.status==Storage.ARCHIVED } }
        assertEquals(2,runBlocking { repo.dao.all().size })
        assertEquals(Storage.ACTIVE,runBlocking { repo.dao.find(ids[1])!!.item.status })
    }
}
