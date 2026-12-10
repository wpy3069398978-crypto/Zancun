package com.stash.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

class UserError(message: String) : IOException(message)

class FileStore(private val context: Context) {
    val root = File(context.filesDir, "images")
    fun file(path: String): File {
        if (!Regex("images/[a-zA-Z0-9._-]{1,100}").matches(path) || path.substringAfter('/') in listOf(".", "..")) throw UserError("图片路径无效")
        return File(root, path.substringAfter('/'))
    }
    fun copy(uri: Uri, current: List<DraftImage>): DraftImage {
        if(!root.exists() && !root.mkdirs()) throw UserError("无法创建图片目录，请检查可用空间")
        if (current.size >= MAX_IMAGES) throw UserError("每条最多保存20张图片")
        if (uri.scheme != "content" && uri.scheme != "android.resource") throw UserError("无法读取这个图片来源")
        val mime = context.contentResolver.getType(uri) ?: "image/*"
        if (!mime.startsWith("image/")) throw UserError("请选择图片文件")
        val ext = when(mime) { "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/heic", "image/heif" -> "heic"; else -> "jpg" }
        val relative = "images/${UUID.randomUUID()}.$ext"
        val target = file(relative)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer); if (count < 0) break
                        size += count
                        if (size > MAX_IMAGE_BYTES) throw UserError("单张图片不能超过25MB")
                        if (size + current.sumOf { it.size } > MAX_ITEM_BYTES) throw UserError("每条图片合计不能超过100MB")
                        if (target.parentFile!!.usableSpace < 2 * 1024 * 1024) throw UserError("手机存储空间不足，请清理后重试")
                        out.write(buffer, 0, count)
                    }
                }
            } ?: throw UserError("图片授权已失效，请重新选择")
            validateImage(target)
            return DraftImage(relative, mime.takeUnless { it == "image/*" } ?: detectMime(target), target.length())
        } catch (e: Exception) { target.delete(); throw e }
    }
    fun validateImage(file: File) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (file.length() == 0L || options.outWidth <= 0 || options.outHeight <= 0) throw UserError("图片损坏或格式不受支持")
    }
    private fun detectMime(file: File): String {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return options.outMimeType ?: "image/jpeg"
    }
    fun sha256(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val b = ByteArray(32768); while (true) { val n = input.read(b); if(n < 0) break; hash.update(b, 0, n) } }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }
    companion object {
        const val MAX_IMAGES = 20
        const val MAX_IMAGE_BYTES = 25L * 1024 * 1024
        const val MAX_ITEM_BYTES = 100L * 1024 * 1024
    }
}
