package com.nuvio.tv.ui.screens.ambient

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

private const val MAX_PHOTOS = 200

/** A folder of pictures on this device or a USB drive it has indexed. */
data class AmbientPhotoAlbum(val id: String, val name: String, val count: Int)

/** One picture, and whether it stands upright once its rotation is applied. */
internal data class AmbientPhoto(val uri: String, val upright: Boolean, val albumId: String = "", val albumName: String = "")

/** The device's own pictures, for Ambient Mode. Everything is empty without the picture permission. */
@Singleton
class AmbientPhotos @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    /** A random pick from [albumId], or from every picture when it is null. */
    suspend fun slides(albumId: String?): List<AmbientSlide> =
        ambientPhotoSlides(query(albumId).shuffled().take(MAX_PHOTOS))

    suspend fun albums(): List<AmbientPhotoAlbum> =
        query(null)
            .filter { it.albumId.isNotEmpty() }
            .groupBy { it.albumId }
            .map { (id, photos) -> AmbientPhotoAlbum(id, photos.first().albumName, photos.size) }
            .sortedBy { it.name.lowercase() }

    private suspend fun query(albumId: String?): List<AmbientPhoto> = withContext(Dispatchers.IO) {
        runCatching {
            val out = ArrayList<AmbientPhoto>()
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.BUCKET_ID,
                    MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                    MediaStore.Images.Media.WIDTH,
                    MediaStore.Images.Media.HEIGHT,
                    MediaStore.Images.Media.ORIENTATION
                ),
                albumId?.let { "${MediaStore.Images.Media.BUCKET_ID} = ?" },
                albumId?.let { arrayOf(it) },
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val album = cursor.getString(1).orEmpty()
                    out += AmbientPhoto(
                        uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)).toString(),
                        upright = isUpright(cursor.getInt(3), cursor.getInt(4), cursor.getInt(5)),
                        albumId = album,
                        albumName = cursor.getString(2) ?: album
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }
}

/** Whether a picture stored as [width] x [height] is taller than wide after turning it by [rotation] degrees. */
internal fun isUpright(width: Int, height: Int, rotation: Int): Boolean =
    if (rotation % 180 == 0) height > width else width > height

/** One slide per photo, except that upright ones go two to a slide. An odd one left over is shown by itself. */
internal fun ambientPhotoSlides(photos: List<AmbientPhoto>): List<AmbientSlide> {
    val slides = ArrayList<AmbientSlide>()
    var waiting: AmbientPhoto? = null
    fun add(first: AmbientPhoto, second: AmbientPhoto? = null) {
        slides += AmbientSlide(
            id = first.uri, title = "", backdropUrl = first.uri, logoUrl = null, genres = emptyList(),
            isPhoto = true, secondPhotoUrl = second?.uri
        )
    }
    photos.forEach { photo ->
        val left = waiting
        when {
            !photo.upright -> add(photo)
            left == null -> waiting = photo
            else -> { add(left, photo); waiting = null }
        }
    }
    waiting?.let { add(it) }
    return slides
}
