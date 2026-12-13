package com.stash.app

import com.stash.app.data.*
import org.junit.Assert.*
import org.junit.Test

class SmartExtractTest {
    private fun check(text: String, type: FieldType, value: String) {
        val fields = SmartExtract.extract(text)
        assertEquals(listOf(type to value), fields.map { it.type to it.value })
    }

    @Test fun pickupCode() = check("丰巢 取件码 482913", FieldType.PICKUP_CODE, "482913")
    @Test fun fengchaoHyphens() = check("取货码：1-2-1234", FieldType.PICKUP_CODE, "1-2-1234")
    @Test fun letterPrefix() = check("取件码\nA1-1234", FieldType.PICKUP_CODE, "A1-1234")
    @Test fun cainiao() = check("领取码 1234-5678", FieldType.PICKUP_CODE, "1234-5678")
    @Test fun verificationExpiry() = check("验证码：827163，5分钟内有效", FieldType.VERIFY_CODE, "827163")
    @Test fun orderNumber() = check("运单号：SF1234567890123", FieldType.ORDER_NO, "SF1234567890123")
    @Test fun phoneNumber() = check("联系电话 13800138000", FieldType.PHONE, "13800138000")
    @Test fun currencyPrefix() = check("合计¥26.26", FieldType.AMOUNT, "26.26")
    @Test fun currencySuffix() = check("合计 26.26元", FieldType.AMOUNT, "26.26")
    @Test fun dateIsNotPickup() = check("取件码：2026-12-13", FieldType.DATE_TIME, "2026-12-13")
    @Test fun phoneIsNotVerification() = check("验证码 13800138000", FieldType.PHONE, "13800138000")
    @Test fun expiryDaysIgnored() = assertTrue(SmartExtract.extract("剩余29天，365天后自动删除").isEmpty())
    @Test fun emptyInput() = assertTrue(SmartExtract.extract("").isEmpty())
    @Test fun duplicateValue() = check("取件码 484848，验证码 484848", FieldType.PICKUP_CODE, "484848")
    @Test fun linkIsIndivisible() = check("https://example.com/p/2026-12-13", FieldType.LINK, "https://example.com/p/2026-12-13")
    @Test fun nearbyCodeHasMediumConfidence() {
        val field = SmartExtract.extract("取件码请在柜机键入 12345678").single()
        assertEquals("12345678", field.value)
        assertEquals(FieldConfidence.MEDIUM, field.confidence)
        assertEquals("取件码请在柜机键入 12345678", field.sourceText)
    }
    @Test fun nearbyCodeStopsAtOtherKeyword() = check("取件码待定，验证码 827163", FieldType.VERIFY_CODE, "827163")
    @Test fun currencyIsNotCode() = check("取件码 123456元", FieldType.AMOUNT, "123456")
    @Test fun orderedAndLimited() {
        val fields = SmartExtract.extract("¥12.34；https://example.com/；2026-12-13；13800138000；订单号 ABC1234567890；验证码 883355；取件码 A1-1234")
        assertEquals(FieldType.entries.take(5), fields.map { it.type })
    }

    @Test fun presetsIgnoreUnrelatedFields() {
        val content = "取件码 482913\n验证码 827163\n运单号 SF1234567890123\n取件点：东门驿站\n合计 ¥26.26\n待办：寄回合同\n2026-12-13"
        fun types(mode: ExtractionMode) = SmartExtract.extract(content, mode).map { it.type }
        assertEquals(listOf(FieldType.PICKUP_CODE, FieldType.ORDER_NO, FieldType.PICKUP_POINT), types(ExtractionMode.PARCEL))
        assertEquals(listOf(FieldType.VERIFY_CODE), types(ExtractionMode.VERIFICATION))
        assertEquals(listOf(FieldType.ORDER_NO, FieldType.AMOUNT), types(ExtractionMode.ORDER))
        assertEquals(listOf(FieldType.DATE_TIME, FieldType.TASK), types(ExtractionMode.TODO))
    }
}
