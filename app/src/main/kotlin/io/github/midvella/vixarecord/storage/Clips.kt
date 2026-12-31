package io.github.midvella.vixarecord.storage

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Images.Media as Images
import android.provider.MediaStore.Video.Media as Video
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Clip(val uri: Uri, val title: String, val bytes: Long, val seconds: Long, val created: Long)

class Clips(private val context: Context) {
    private val resolver = context.contentResolver
    private val videos = Video.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val folder = "${Environment.DIRECTORY_MOVIES}/VixaRecord/"

    fun create(pattern: String): Uri {
        val stamp = SimpleDateFormat("${pattern}_HH-mm-ss", Locale.ROOT).format(Date())
        return checkNotNull(resolver.insert(videos, ContentValues().apply {
            put(Video.DISPLAY_NAME, "Vixa_$stamp.mp4")
            put(Video.MIME_TYPE, "video/mp4")
            put(Video.RELATIVE_PATH, folder)
            put(Video.IS_PENDING, 1)
        }))
    }

    fun saveImage(picture: Bitmap, pattern: String) {
        val stamp = SimpleDateFormat("${pattern}_HH-mm-ss", Locale.ROOT).format(Date())
        val uri = checkNotNull(resolver.insert(Images.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            ContentValues().apply {
                put(Images.DISPLAY_NAME, "Vixa_$stamp.png")
                put(Images.MIME_TYPE, "image/png")
                put(Images.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/VixaRecord/")
                put(Images.IS_PENDING, 1)
            }))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use {
                check(picture.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            check(resolver.update(uri, ContentValues().apply { put(Images.IS_PENDING, 0) }, null, null) == 1)
        } catch (e: Exception) {
            delete(uri)
            throw e
        }
    }

    // Check the actual MP4 index if a vendor muxer reports an error on stop.
    fun hasVideoSample(uri: Uri): Boolean = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val video = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: return@runCatching false
            extractor.selectTrack(video)
            extractor.sampleSize > 0
        } finally {
            extractor.release()
        }
    }.getOrDefault(false)

    fun publish(uri: Uri) {
        check(resolver.update(uri, ContentValues().apply { put(Video.IS_PENDING, 0) }, null, null) == 1)
    }

    fun delete(uri: Uri) = runCatching { resolver.delete(uri, null, null) == 1 }.getOrDefault(false)

    fun list(order: Order): List<Clip> {
        val sort = when (order) {
            Order.NEWEST -> Video.DATE_ADDED
            Order.LARGEST -> Video.SIZE
            Order.LONGEST -> Video.DURATION
        }
        val fields = arrayOf(Video._ID, Video.DISPLAY_NAME, Video.SIZE, Video.DURATION, Video.DATE_ADDED)
        val filter = "${Video.RELATIVE_PATH}=? AND ${Video.IS_PENDING}=0 AND ${Video.OWNER_PACKAGE_NAME}=?"
        val args = arrayOf(folder, context.packageName)
        return checkNotNull(resolver.query(videos, fields, filter, args, "$sort DESC, ${Video._ID} DESC")).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(Clip(ContentUris.withAppendedId(videos, cursor.getLong(0)),
                        cursor.getString(1), cursor.getLong(2), cursor.getLong(3) / 1000,
                        cursor.getLong(4) * 1000))
                }
            }
        }
    }

    companion object {
        fun play(uri: Uri) = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        fun share(uris: List<Uri>): Intent {
            val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND)
                .putExtra(Intent.EXTRA_STREAM, uris.single())
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            return Intent.createChooser(intent.setType("video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
        }
    }
}
