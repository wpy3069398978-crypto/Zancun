package com.stash.app.data

enum class FieldType(val label: String) {
    PICKUP_CODE("取件码"), VERIFY_CODE("验证码"), ORDER_NO("订单号"), PHONE("手机号"),
    DATE_TIME("日期时间"), LINK("链接"), AMOUNT("金额"), OTHER("其他"),
    PICKUP_POINT("取件点"), TASK("待办")
}

enum class FieldConfidence { HIGH, MEDIUM, LOW }
enum class ExtractionMode { AUTO, PARCEL, VERIFICATION, ORDER, TODO }

data class ExtractedField(
    val type: FieldType,
    val value: String,
    val confidence: FieldConfidence,
    val sourceText: String
) {
    val label get() = type.label
}

object SmartExtract {
    const val MAX_FIELDS = 5
    const val MAX_VALUE_LENGTH = 4096
    private const val pickup = "取件码|提货码|提取码|取货码|领取码"
    private const val verify = "验证码|校验码|动态码"
    private const val order = "订单号|运单号|快递单号"
    private const val end = "(?![A-Za-z0-9-])"
    private val pickupDirect = after(pickup, "[0-9]{1,4}-[0-9]{1,2}-[0-9]{3,4}|[A-Za-z][0-9]{1,3}-[0-9]{3,4}|[0-9]{4}-[0-9]{4}|[A-Za-z0-9]{4,8}")
    private val verification = after(verify, "[0-9]{4,6}")
    private val orderNumber = after(order, "[A-Za-z0-9]{10,20}")
    private val pickupKeyword = Regex(pickup)
    private val nearbyNumber = Regex("(?<![A-Za-z0-9-])[0-9]{6,8}$end")
    private val otherKeyword = Regex("$pickup|$verify|$order|[。；;！？]")
    private val phone = Regex("(?<![0-9])1[3-9][0-9]{9}(?![0-9])")
    private val dateTime = Regex("(?<![0-9])(?:[0-9]{4}[-/.](?:0?[1-9]|1[0-2])[-/.](?:0?[1-9]|[12][0-9]|3[01])|(?:[0-9]{4}年)?(?:0?[1-9]|1[0-2])月(?:0?[1-9]|[12][0-9]|3[01])日|(?:[01]?[0-9]|2[0-3]):[0-5][0-9])(?![0-9])")
    private val amount = Regex("[¥￥]\\s*([0-9]+(?:\\.[0-9]{1,2})?)(?![0-9.])|(?<![0-9.])([0-9]+(?:\\.[0-9]{1,2})?)\\s*元")
    private val pickupPoint = Regex("(?:取件点|取件地址|提货地点|取货地点)[ \\t:：]*([^\\r\\n，,。；;]{2,100})")
    private val task = Regex("(?:待办|提醒事项|任务)[ \\t]*[:：][ \\t]*([^\\r\\n。；;]{2,100})")

    private fun after(keyword: String, value: String) = Regex("(?:$keyword)[\\s:：]*($value)$end")

    fun extract(text: String, mode: ExtractionMode = ExtractionMode.AUTO): List<ExtractedField> {
        val allowed = when (mode) {
            ExtractionMode.AUTO -> FieldType.entries.toSet()
            ExtractionMode.PARCEL -> setOf(FieldType.PICKUP_CODE, FieldType.ORDER_NO, FieldType.PICKUP_POINT)
            ExtractionMode.VERIFICATION -> setOf(FieldType.VERIFY_CODE)
            ExtractionMode.ORDER -> setOf(FieldType.ORDER_NO, FieldType.AMOUNT)
            ExtractionMode.TODO -> setOf(FieldType.DATE_TIME, FieldType.TASK)
        }
        val fields = mutableListOf<ExtractedField>()
        val claimed = mutableListOf<IntRange>()
        val seen = mutableSetOf<String>()
        val links = LinkParser.links(text).flatMap { link ->
            Regex(Regex.escape(link)).findAll(text).map { it.range to link }.toList()
        }.sortedBy { it.first.first }
        val dates = dateTime.findAll(text).toList()
        val amounts = amount.findAll(text).toList()
        // Treat date, URL and currency tokens as indivisible, so a code cannot claim a substring.
        val protected = links.map { it.first } + dates.map { it.range } + amounts.map { it.range }
        fun overlaps(range: IntRange, ranges: List<IntRange>) = ranges.any { range.first <= it.last && it.first <= range.last }
        fun add(type: FieldType, value: String, range: IntRange, source: String, confidence: FieldConfidence = FieldConfidence.HIGH) {
            if (fields.size >= MAX_FIELDS || value.length > MAX_VALUE_LENGTH || overlaps(range, claimed)) return
            claimed += range
            if (seen.add(value)) fields += ExtractedField(type, value, confidence, source.take(1000))
        }
        fun codes(pattern: Regex, type: FieldType) {
            for (match in pattern.findAll(text)) {
                val token = match.groups[1] ?: continue
                if (token.value.any(Char::isDigit) && !overlaps(token.range, protected)) {
                    add(type, token.value, token.range, match.value)
                }
            }
        }
        if (FieldType.PICKUP_CODE in allowed) {
            codes(pickupDirect, FieldType.PICKUP_CODE)
            for (keyword in pickupKeyword.findAll(text)) {
                val start = keyword.range.last + 1
                val window = text.substring(start, minOf(text.length, start + 20))
                val boundary = otherKeyword.find(window)?.range?.first ?: window.length
                if (claimed.any { it.first in start until (start + boundary) }) continue
                for (candidate in nearbyNumber.findAll(window.take(boundary))) {
                    val range = (start + candidate.range.first)..(start + candidate.range.last)
                    val next = text.getOrNull(range.last + 1)
                    if (next?.let { it.isLetterOrDigit() && it.code < 128 || it in "-天元年月日" } == true ||
                        overlaps(range, protected)) continue
                    add(FieldType.PICKUP_CODE, candidate.value, range,
                        text.substring(keyword.range.first, range.last + 1), FieldConfidence.MEDIUM)
                    break
                }
            }
        }
        if (FieldType.VERIFY_CODE in allowed) codes(verification, FieldType.VERIFY_CODE)
        if (FieldType.ORDER_NO in allowed) codes(orderNumber, FieldType.ORDER_NO)
        if (FieldType.PHONE in allowed) for (match in phone.findAll(text)) if (!overlaps(match.range, protected)) {
            add(FieldType.PHONE, match.value, match.range, match.value)
        }
        if (FieldType.DATE_TIME in allowed) for (match in dates) if (!overlaps(match.range, links.map { it.first })) {
            add(FieldType.DATE_TIME, match.value, match.range, match.value)
        }
        if (FieldType.LINK in allowed) for ((range, link) in links) add(FieldType.LINK, link, range, link)
        if (FieldType.AMOUNT in allowed) for (match in amounts) {
            val number = match.groups[1] ?: match.groups[2] ?: continue
            add(FieldType.AMOUNT, number.value, match.range, match.value)
        }
        fun labeledText(pattern: Regex, type: FieldType) {
            if (type !in allowed) return
            for (match in pattern.findAll(text)) {
                val token = match.groups[1] ?: continue
                val value = token.value.trim()
                if (value.isNotBlank() && !overlaps(token.range, protected)) add(type, value, token.range, match.value)
            }
        }
        labeledText(pickupPoint, FieldType.PICKUP_POINT)
        labeledText(task, FieldType.TASK)
        return fields
    }
}
