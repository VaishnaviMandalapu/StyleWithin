package com.example.stylewithinapp

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Copies bundled demonstration clothing photos into Pictures/StyleWithin.
 *
 * Android 10+ scoped storage allows this app-owned media export without
 * requesting broad storage permissions. On older Android versions the
 * importer safely skips the export rather than requesting legacy storage
 * access solely for demonstration images.
 *
 * A partial import is safe: each destination filename is checked before
 * insertion, and the completion flag is written only after every item
 * has been imported or was already present.
 */
object SamplePhotoImporter {
    private const val PREFS_NAME = "stylewithin_sample_import"
    private const val IMPORT_COMPLETE = "import_complete"
    private const val TAG = "SamplePhotoImporter"
    private const val RELATIVE_DIRECTORY = "Pictures/StyleWithin/"

    private data class SamplePhoto(val resourceId: Int, val fileName: String)

    private val samplePhotos = listOf(
        SamplePhoto(R.drawable.black_shoes, "stylewithin_black_shoes.jpg"),
        SamplePhoto(R.drawable.grey_shoes, "stylewithin_grey_shoes.jpg"),
        SamplePhoto(R.drawable.white_shoes, "stylewithin_white_shoes.jpg"),
        SamplePhoto(R.drawable.blue_shoes, "stylewithin_blue_shoes.jpg"),
        SamplePhoto(R.drawable.white_shirt, "stylewithin_white_shirt.jpg"),
        SamplePhoto(R.drawable.red_jacket, "stylewithin_red_jacket.jpg"),
        SamplePhoto(R.drawable.black_sportswear, "stylewithin_black_sportswear.jpg"),
        SamplePhoto(R.drawable.red_sportswear, "stylewithin_red_sportswear.jpg"),
        SamplePhoto(R.drawable.brown_sportswear, "stylewithin_brown_sportswear.jpg"),
        SamplePhoto(R.drawable.black_dress, "stylewithin_black_dress.jpg"),
        SamplePhoto(R.drawable.blue_dress, "stylewithin_blue_dress.jpg"),
        SamplePhoto(R.drawable.pinkfloral_dress, "stylewithin_pinkfloral_dress.jpg"),
        SamplePhoto(R.drawable.saree_dresses, "stylewithin_saree_dresses.jpg"),
        SamplePhoto(R.drawable.babypink_bags, "stylewithin_babypink_bag.jpg"),
        SamplePhoto(R.drawable.beige_bags, "stylewithin_beige_bag.jpg"),
        SamplePhoto(R.drawable.purple_bag, "stylewithin_purple_bag.jpg"),
        SamplePhoto(R.drawable.goldchain_accessories, "stylewithin_gold_chain.jpg"),
        SamplePhoto(R.drawable.goldring_accessories, "stylewithin_gold_ring.jpg")
    )

    suspend fun importIfNeeded(context: Context) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Log.i(TAG, "Sample photo export requires Android 10+; in-app samples remain available.")
            return@withContext
        }

        val appContext = context.applicationContext
        val preferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (preferences.getBoolean(IMPORT_COMPLETE, false)) return@withContext

        var allImported = true
        for (sample in samplePhotos) {
            try {
                if (!alreadyExists(appContext, sample.fileName)) {
                    importOne(appContext, sample)
                }
            } catch (exception: Exception) {
                allImported = false
                Log.w(TAG, "Could not import ${sample.fileName}; it will be retried.", exception)
            }
        }

        if (allImported) {
            preferences.edit().putBoolean(IMPORT_COMPLETE, true).apply()
        }
    }

    private fun alreadyExists(context: Context, fileName: String): Boolean {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ?"
        context.contentResolver.query(
            collection,
            projection,
            selection,
            arrayOf(fileName, RELATIVE_DIRECTORY),
            null
        )?.use { cursor ->
            return cursor.moveToFirst()
        }
        return false
    }

    private fun importOne(context: Context, sample: SamplePhoto) {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, sample.fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, RELATIVE_DIRECTORY)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = context.contentResolver.insert(collection, values)
            ?: error("MediaStore did not create a destination for ${sample.fileName}")

        try {
            context.contentResolver.openOutputStream(uri)?.use { output ->
                context.resources.openRawResource(sample.resourceId).use { input ->
                    input.copyTo(output)
                }
            } ?: error("Could not open destination stream for ${sample.fileName}")

            val publishValues = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, publishValues, null, null)
        } catch (exception: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw exception
        }
    }
}
