/*
 * Orion Viewer - pdf, djvu, xps and cbz file viewer for android devices
 *
 * Copyright (C) 2011-2013  Michael Bogdanov & Co
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package universe.constellation.orion.viewer.prefs

import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import universe.constellation.orion.viewer.OptionActions
import universe.constellation.orion.viewer.PageOptions
import universe.constellation.orion.viewer.PageWalker
import universe.constellation.orion.viewer.R
import universe.constellation.orion.viewer.device.EInkDevice
import universe.constellation.orion.viewer.errorInDebug
import universe.constellation.orion.viewer.filemanager.OrionFileManagerActivity
import universe.constellation.orion.viewer.log
import universe.constellation.orion.viewer.prefs.OrionApplication.Companion.instance
import java.io.Serializable

class GlobalOptions(
    context: OrionApplication,
    prefs: SharedPreferences
) : PreferenceWrapper(prefs), Serializable, PageOptions {
    var recentFiles = mutableListOf<RecentEntry>()

    private val registeredPreferences = mutableMapOf<String, Preference<*>>()

    /* Caution: The preference manager does not currently store a strong reference to the listener.
    You must store a strong reference to the listener, or it will be susceptible to garbage collection.
    We recommend you keep a reference to the listener in the instance data of an object that will exist as long as you need the listener. */
    private val onSharedPreferenceChangeListener: OnSharedPreferenceChangeListener

    init {
        for (i in 0 until MAX_RECENT_ENTRIES) {
            val entry = prefs.getString(RECENT_PREFIX + i, null)
            if (entry == null) {
                break
            } else {
                recentFiles.add(RecentEntry(entry))
            }
        }

        //TODO ?
        onSharedPreferenceChangeListener =
            OnSharedPreferenceChangeListener { preferences1: SharedPreferences, name: String? ->
                log("onSharedPreferenceChanged $name")

                registeredPreferences[name]?.update()?.also {
                    return@OnSharedPreferenceChangeListener
                }

                val activity = context.viewActivity
                if (activity != null) {
                    if (SCREEN_OVERLAPPING_HORIZONTAL == name) {
                        OptionActions.SCREEN_OVERLAPPING_HORIZONTAL.doAction(
                            activity,
                            horizontalOverlapping,
                            verticalOverlapping
                        )
                    } else if (SCREEN_OVERLAPPING_VERTICAL == name) {
                        OptionActions.SCREEN_OVERLAPPING_VERTICAL.doAction(
                            activity,
                            horizontalOverlapping,
                            verticalOverlapping
                        )
                    } else if (DAY_NIGHT_MODE == name || ReadingPeriod.entries.any { it.owns(name) }) {
                        if (DAY_NIGHT_MODE == name && activity.isNewUI) activity.mainMenu.updateReadingMode()
                        context.currentBookParameters?.let { activity.controller?.changeColorMode(it, true) }
                    } else if (APP_LANGUAGE == name) {
                        context.setLanguage(appLanguage)
                    } else if (name == DRAW_OFF_PAGE || name == DAY_BACKGROUND || name == NIGHT_BACKGROUND) {
                        activity.fullScene.updateBackground()
                    }
                }

                if (DEBUG == name) {
                    context.startOrStopDebugLogger(getBooleanProperty(DEBUG, false))
                }
            }

        prefs.registerOnSharedPreferenceChangeListener(onSharedPreferenceChangeListener)
    }


    val lastOpenedDirectory: String?
        get() = getNullableStringProperty(OrionFileManagerActivity.LAST_OPENED_DIRECTORY, null)

    fun addRecentEntry(newEntry: RecentEntry) {
        recentFiles.remove(newEntry)
        recentFiles.add(0, newEntry)

        if (recentFiles.size > MAX_RECENT_ENTRIES) {
            recentFiles.removeAt(recentFiles.lastIndex)
        }
    }

    fun removeRecentEntry(toRemove: RecentEntry) {
        recentFiles.remove(toRemove)
        saveRecentFiles()
    }

    fun saveRecentFiles() {
        log("Saving recent files...")
        var i = 0
        val editor = prefs.edit()
        val iterator: Iterator<RecentEntry> = recentFiles.iterator()
        while (iterator.hasNext()) {
            val next = iterator.next()
            editor.putString(RECENT_PREFIX + i, next.path)
            i++
        }
        //delete last entry on delete
        editor.remove(RECENT_PREFIX + i)
        editor.apply()
    }

    data class RecentEntry(val path: String) : Serializable {
        val lastPathElement: String
            get() = path.substring(path.lastIndexOf("/") + 1)

        override fun toString(): String {
            return lastPathElement
        }
    }


    val isSwapKeys: Boolean
        get() = getBooleanProperty(SWAP_KEYS, false)


    val defaultZoom: Int
        get() = getIntFromStringProperty(DEFAULT_ZOOM, 0)

    val defaultContrast: Int
        get() = getIntFromStringProperty(DEFAULT_CONTRAST, 100)

    /**
     * The default manual crop margins, in percent of the page (0..[DEFAULT_CROP_MAX]): a new book
     * starts with them, a change applies to the open book too (BookPreferenceKeyX.CROP_LEFT...).
     */
    val defaultCropLeft: Int
        get() = defaultCrop(DEFAULT_CROP_LEFT)

    val defaultCropRight: Int
        get() = defaultCrop(DEFAULT_CROP_RIGHT)

    val defaultCropTop: Int
        get() = defaultCrop(DEFAULT_CROP_TOP)

    val defaultCropBottom: Int
        get() = defaultCrop(DEFAULT_CROP_BOTTOM)

    private fun defaultCrop(key: String): Int =
        prefs.getInt(key, 0).coerceIn(0, DEFAULT_CROP_MAX)


    internal fun offPageBackground(night: Boolean): OffPageBackground {
        val key = if (night) NIGHT_BACKGROUND else DAY_BACKGROUND
        // Older settings and backups have a single checkbox for both periods.
        val drawOffPage = getBooleanProperty(DRAW_OFF_PAGE, instance.device !is EInkDevice)
        return OffPageBackground.parse(getStringProperty(key, ""), drawOffPage)
    }

    val isActionBarVisible: Boolean
        get() = getBooleanProperty(SHOW_ACTION_BAR.key, SHOW_ACTION_BAR.defaultValue)

    val isShowTapHelp: Boolean
        get() = getBooleanProperty(SHOW_TAP_HELP, true)

    val isNewUI: Boolean
        get() = !getBooleanProperty(OLD_UI, false)

    fun getActionCode(i: Int, j: Int, isLong: Boolean): Int {
        val key = OrionTapActivity.getKey(i, j, isLong)
        var code = getInt(key, -1)
        if (code == -1) {
            code = getInt(key, OrionTapActivity.getDefaultAction(i, j, isLong))
        }
        return code
    }

    val defaultDictionary: String
        get() = getStringProperty(DICTIONARY, DEFAULT_DICTIONARY)

    val einkRefreshAfter: Int
        get() = getIntFromStringProperty(EINK_TOTAL_AFTER, 10)

    val isEinkOptimization: Boolean
        get() = getBooleanProperty(EINK_OPTIMIZATION, false)

    val longCrop: Int
        get() = getIntFromStringProperty(LONG_CROP_VALUE, 10)

    override val verticalOverlapping: Int
        get() = getIntFromStringProperty(SCREEN_OVERLAPPING_VERTICAL, 3)

    override val horizontalOverlapping: Int
        get() = getIntFromStringProperty(SCREEN_OVERLAPPING_HORIZONTAL, 3)

    val brightness: Int
        get() = getIntFromStringProperty(BRIGHTNESS, 100)

    val isCustomBrightness: Boolean
        get() = getBooleanProperty(CUSTOM_BRIGHTNESS, false)

    val isOpenRecentBook: Boolean
        get() = getBooleanProperty(OPEN_RECENT_BOOK, false)


    val applicationTheme: String
        get() = getStringProperty(APPLICATION_THEME, APPLICATION_THEME_DEFAULT)

    val appLanguage: String
        get() = getStringProperty(APP_LANGUAGE, DEFAULT_LANGUAGE)

    val walkOrder: String
        get() = getStringProperty(WALK_ORDER, PageWalker.WALK_ORDER.ABCD.name)

    val pageLayout: Int
        get() = getInt(PAGE_LAYOUT, 0)

    val colorMode: String
        get() = getStringProperty(COLOR_MODE, "CM_NORMAL")

    val customColors: String
        get() = getStringProperty(CUSTOM_COLORS, "")

    var nightReading: Boolean
        get() = getStringProperty(DAY_NIGHT_MODE, "DAY") == "NIGHT"
        set(value) = saveStringProperty(DAY_NIGHT_MODE, if (value) "NIGHT" else "DAY")

    val nightColorMode: String
        get() = getStringProperty(NIGHT_COLOR_MODE, "CM_INVERTED")

    val nightCustomColors: String
        get() = getStringProperty(NIGHT_CUSTOM_COLORS, "")

    val SCREEN_BACKLIGHT_TIMEOUT = pref("SCREEN_BACKLIGHT_TIMEOUT", 10, stringAsInt = true)

    val FULL_SCREEN= pref("FULL_SCREEN", false)

    val SHOW_ACTION_BAR = pref(Companion.SHOW_ACTION_BAR, true)

    val LONG_TAP_ACTION = pref(Companion.LONG_TAP_ACTION, context.resources.getString(R.string.action_key_select_text_new))

    val DOUBLE_TAP_ACTION = pref(Companion.DOUBLE_TAP_ACTION, context.resources.getString(R.string.action_key_select_word_and_translate_new))

    val OPEN_LINKS_BY_TAP = pref(Companion.OPEN_LINKS_BY_TAP, true)

    val SHOW_BATTERY_STATUS = pref(Companion.SHOW_BATTERY_STATUS, true)

    val STATUS_BAR_POSITION = pref(Companion.STATUS_BAR_POSITION, "TOP")

    val STATUS_BAR_SIZE = pref(Companion.STATUS_BAR_SIZE, "MEDIUM")

    val SHOW_OFFSET_ON_STATUS_BAR = pref(Companion.SHOW_OFFSET_ON_STATUS_BAR, true)

    /** The offset as a map of the page instead of pixel numbers. */
    val SHOW_OFFSET_AS_MAP = pref("SHOW_OFFSET_AS_MAP", true)

    val SHOW_TIME_ON_STATUS_BAR = pref(Companion.SHOW_TIME_ON_STATUS_BAR, true)

    val DRAW_PAGE_BORDER = pref("DRAW_PAGE_BORDER", true)

    val OPEN_ARCHIVES_AS_COMICS = pref("OPEN_ARCHIVES_AS_COMICS", false)

    /** Between consecutive pages in the continuous mode, in dp: 0 joins them, as webtoons need. */
    val PAGE_GAP = pref("PAGE_GAP", 2, stringAsInt = true)

    //read by the touch processors on every gesture, so a change applies without a restart
    val ENABLE_TOUCH_MOVE = pref(Companion.ENABLE_TOUCH_MOVE, true)

    val ENABLE_MOVE_ON_PINCH_ZOOM = pref(Companion.ENABLE_MOVE_ON_PINCH_ZOOM, false)

    /** The query of the latest search in any book: what the search box offers in a book not searched yet. */
    val LAST_SEARCH_QUERY = pref("LAST_SEARCH_QUERY", "")

    /**
     * The key (R.string.survey_key) of the survey whose link was opened last: the "!" on the
     * contribution tab is shown only for another one, so a new survey brings it back.
     */
    val OPENED_SURVEY = pref("OPENED_SURVEY", "")

    /** Whether the start dialog asking for the storage access was ever shown: the first sight apart from the repeats in analytics. */
    val PERMISSION_DIALOG_SHOWN = pref("PERMISSION_DIALOG_SHOWN", false)

    fun <T> subscribe(pref: Preference<T>) {
        registeredPreferences.put(pref.key, pref)?.also {
            errorInDebug("Pref with key ${pref.key} already registered: $pref ")
        }
    }

    companion object {
        const val MAX_RECENT_ENTRIES: Int = 20

        internal const val RECENT_PREFIX = "recent_"

        const val DISABLE = "DISABLE"

        const val SWAP_KEYS: String = "SWAP_KEYS"

        const val DEFAULT_ZOOM: String = "DEFAULT_ZOOM"

        const val DEFAULT_CONTRAST: String = "DEFAULT_CONTRAST_3"

        /**
         * The default crop margins go from 0 to this: a default for every book only crops, and
         * needs less than the crop dialog's -10..40% for one book.
         */
        const val DEFAULT_CROP_MAX: Int = 15

        const val DEFAULT_CROP_LEFT: String = "DEFAULT_CROP_LEFT"

        const val DEFAULT_CROP_RIGHT: String = "DEFAULT_CROP_RIGHT"

        const val DEFAULT_CROP_TOP: String = "DEFAULT_CROP_TOP"

        const val DEFAULT_CROP_BOTTOM: String = "DEFAULT_CROP_BOTTOM"

        const val APPLY_AND_CLOSE: String = "APPLY_AND_CLOSE"

        const val FULL_SCREEN: String = "FULL_SCREEN"

        const val DRAW_OFF_PAGE: String = "DRAW_OFF_PAGE"
        const val DAY_BACKGROUND = "DAY_BACKGROUND"
        const val NIGHT_BACKGROUND = "NIGHT_BACKGROUND"

        const val SHOW_ACTION_BAR: String = "SHOW_ACTION_BAR"

        const val DOUBLE_TAP_ACTION: String = "DOUBLE_TAP_ACTION"

        const val OPEN_LINKS_BY_TAP: String = "OPEN_LINKS_BY_TAP"

        const val SHOW_BATTERY_STATUS: String = "SHOW_BATTERY_STATUS"

        const val STATUS_BAR_POSITION: String = "STATUS_BAR_POSITION"

        const val STATUS_BAR_SIZE: String = "STATUS_BAR_SIZE"

        const val LONG_TAP_ACTION: String = "LONG_TAP_ACTION"

        const val OLD_UI: String = "OLD_UI"

        const val SHOW_OFFSET_ON_STATUS_BAR: String = "SHOW_OFFSET_ON_STATUS_BAR"

        const val SHOW_TIME_ON_STATUS_BAR: String = "SHOW_TIME_ON_STATUS_BAR"

        const val TAP_ZONE: String = "TAP_ZONE"

        const val SCREEN_ORIENTATION: String = "SCREEN_ORIENTATION"

        const val EINK_OPTIMIZATION: String = "EINK_OPTIMIZATION"

        const val EINK_TOTAL_AFTER: String = "EINK_TOTAL_AFTER"

        const val DICTIONARY: String = "DICTIONARY"

        const val DEFAULT_DICTIONARY: String = "GOOGLE"

        const val LONG_CROP_VALUE: String = "LONG_CROP_VALUE"

        const val SCREEN_OVERLAPPING_HORIZONTAL: String = "SCREEN_OVERLAPPING_HORIZONTAL"

        const val SCREEN_OVERLAPPING_VERTICAL: String = "SCREEN_OVERLAPPING_VERTICAL"

        const val DEBUG: String = "DEBUG"

        const val BRIGHTNESS: String = "BRIGHTNESS"

        const val CUSTOM_BRIGHTNESS: String = "CUSTOM_BRIGHTNESS"

        const val APPLICATION_THEME: String = "APPLICATION_THEME"

        const val APPLICATION_THEME_DEFAULT: String = "DEFAULT"

        const val APP_LANGUAGE: String = "LANGUAGE"

        const val OPEN_RECENT_BOOK: String = "OPEN_RECENT_BOOK"

        const val DAY_NIGHT_MODE: String = "DAY_NIGHT_MODE"

        const val WALK_ORDER: String = "WALK_ORDER"

        const val PAGE_LAYOUT: String = "PAGE_LAYOUT"

        const val COLOR_MODE: String = "COLOR_MODE"
        const val CUSTOM_COLORS: String = "CUSTOM_COLORS"
        const val NIGHT_COLOR_MODE = "NIGHT_COLOR_MODE"
        const val NIGHT_CUSTOM_COLORS = "NIGHT_CUSTOM_COLORS"

        const val SHOW_TAP_HELP: String = "SHOW_TAP_HELP"

        const val TEST_SCREEN_WIDTH: String = "TEST_SCREEN_WIDTH"

        const val TEST_SCREEN_HEIGHT: String = "TEST_SCREEN_HEIGHT"

        const val OPEN_AS_TEMP_BOOK: String = "OPEN_AS_TEMP_BOOK"

        const val TEST_FLAG: String = "ORION_VIEWER_TEST_FLAG"

        const val ENABLE_TOUCH_MOVE: String = "ENABLE_TOUCH_MOVE"

        const val ENABLE_MOVE_ON_PINCH_ZOOM: String = "ENABLE_MOVE_ON_PINCH_ZOOM"

        const val VERSION: String = "VERSION"

        const val DEFAULT_LANGUAGE: String = "DEFAULT"
    }
}
