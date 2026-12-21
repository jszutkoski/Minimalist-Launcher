package com.jszutkoski.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject

/**
 * The settings in a file, kept or brought back wherever the user says: Android's own file
 * screens give access to that one file, so there is no permission to ask for.
 */
object SettingsFile {
    private const val REQUEST_SAVE = 2
    private const val REQUEST_OPEN = 3

    /** Far more than the settings ever take: anything longer is some other file. */
    private const val MAX_BYTES = 1_000_000

    /** Android's screen to choose where the new file goes; [onAnswer] writes it. */
    fun askWhereToSave(activity: Activity) = ask(
        activity,
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "minimalist-${LocalDate.now()}.json"),
        REQUEST_SAVE,
    )

    /** Android's screen to choose the file; [onAnswer] reads it. Any type: not every file app knows a JSON file. */
    fun askWhichToOpen(activity: Activity) = ask(activity, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), REQUEST_OPEN)

    private fun ask(activity: Activity, intent: Intent, request: Int): Boolean = try {
        @Suppress("DEPRECATION")
        activity.startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), request)
        true
    } catch (e: RuntimeException) {
        warn("No file screen", e)
        false
    }

    /**
     * What to do with the file chosen, to run off the main thread as it may be in the cloud; it
     * gives the text that says how it went. Null for any other answer, or when none was chosen.
     */
    fun onAnswer(context: Context, requestCode: Int, resultCode: Int, data: Intent?): (() -> Int)? {
        val uri = data?.data?.takeIf { resultCode == Activity.RESULT_OK } ?: return null
        return when (requestCode) {
            REQUEST_SAVE -> { { if (save(context, uri)) R.string.settings_saved else R.string.settings_not_saved } }
            REQUEST_OPEN -> { { if (open(context, uri)) R.string.settings_restored else R.string.settings_not_restored } }
            else -> null
        }
    }

    private fun save(context: Context, uri: Uri): Boolean = try {
        // Over an older file, nothing of it is left at the end.
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Prefs(context).export().toString(2).toByteArray()) }
        true
    } catch (e: Exception) {
        // The place chosen went away, is full or refused.
        warn("Could not save the settings", e)
        false
    }

    /** All of [stream] as text, or null once it is too long to be the settings. */
    private fun readShort(stream: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) return bytes.toString(Charsets.UTF_8.name())
            bytes.write(buffer, 0, count)
            if (bytes.size() > MAX_BYTES) return null
        }
    }

    private fun open(context: Context, uri: Uri): Boolean = try {
        val text = context.contentResolver.openInputStream(uri)!!.use(::readShort)
        val prefs = Prefs(context)
        val taken = text != null && prefs.import(JSONObject(text))
        // Off on both screens now: the last place kept for the weather goes, as when it is turned off.
        if (taken && ClockScreen.entries.none(prefs::weather)) Weather.forget(context)
        taken
    } catch (e: JSONException) {
        warn("Not a settings file", e)
        false
    } catch (e: Exception) {
        warn("Could not read the settings", e)
        false
    }
}
