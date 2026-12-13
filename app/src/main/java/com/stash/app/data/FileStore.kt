package com.stash.app.data

import com.stash.app.i18n.tr
import com.stash.app.R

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
        if (!Regex("images/[a-zA-Z0-9._-]{1,100}").matches(path) || path.substringAfter('/') in listOf(".", "..")) throw UserError(tr(R.string.invalid_image_path_6c244c))
        return File(root, path.substringAfter('/'))
    }
    fun copy(uri: Uri, current: List<DraftImage>): DraftImage {
        if(!root.exists() && !root.mkdirs()) throw UserError(tr(R.string.cannot_create_the_image_folder_check_available_stora_4986ce))
        if (current.size >= MAX_IMAGES) throw UserError(tr(R.string.you_can_save_up_to_20_images_per_item_71a4f3))
        if (uri.scheme != "content" && uri.scheme != "android.resource") throw UserError(tr(R.string.cannot_read_images_from_this_source_5bf133))
        val mime = context.contentResolver.getType(uri) ?: "image/*"
        if (!mime.startsWith("image/")) throw UserError(tr(R.string.select_an_image_file_ed35aa))
        val ext = when(mime) { "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; "image/heic", "image/heif" -> "heic"; else -> "jpg" }
        val relative = "images/${UUID.randomUUID()}.${ext}"
        val target = file(relative)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer); if (count < 0) break
                        size += count
                        if (size > MAX_IMAGE_BYTES) throw UserError(tr(R.string.each_image_must_be_25_mb_or_smaller_4c8681))
                        if (size + current.sumOf { it.size } > MAX_ITEM_BYTES) throw UserError(tr(R.string.images_in_one_item_must_total_100_mb_or_less_74cfe7))
                        if (target.parentFile!!.usableSpace < 2 * 1024 * 1024) throw UserError(tr(R.string.your_device_is_low_on_storage_free_some_space_and_tr_706319))
                        out.write(buffer, 0, count)
                    }
                }
            } ?: throw UserError(tr(R.string.image_access_has_expired_select_it_again_47d78c))
            validateImage(target)
            return DraftImage(relative, mime.takeUnless { it == "image/*" } ?: detectMime(target), target.length())
        } catch (e: Exception) { target.delete(); throw e }
    }
    fun validateImage(file: File) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (file.length() == 0L || options.outWidth <= 0 || options.outHeight <= 0) throw UserError(tr(R.string.this_image_is_damaged_or_its_format_is_not_supported_cf1aec))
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
