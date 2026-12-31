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

package universe.constellation.orion.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import universe.constellation.orion.viewer.android.openLinkOrCopy
import universe.constellation.orion.viewer.android.useSafeLinks
import universe.constellation.orion.viewer.prefs.OrionTapActivity
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar

class OrionHelpActivity : OrionBaseActivity() {

    class InfoFragment : SectionsFragment(R.layout.general_help) {
        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            view.bindHeader(R.string.menu_help_text, R.drawable.orion_book)
            view.findViewById<TableLayout>(R.id.help_tap_map).showDefaultTapZones()
            section(view, R.id.help_start_heading, R.id.help_start)
            section(view, R.id.help_menu_heading, R.id.help_menu)
            val firstVisit = savedInstanceState == null
            section(view, R.id.help_zoom_heading, R.id.help_zoom, firstVisit)
            section(view, R.id.help_crop_heading, R.id.help_crop, firstVisit)
            section(view, R.id.help_navigation_heading, R.id.help_navigation, firstVisit)
            section(view, R.id.help_taps_heading, R.id.help_taps, firstVisit)
            section(view, R.id.help_dictionary_heading, R.id.help_dictionary, firstVisit)
            section(view, R.id.help_bookmarks_heading, R.id.help_bookmarks, firstVisit)
            section(view, R.id.help_settings_heading, R.id.help_settings, firstVisit)
        }
    }

    class StarDialog : DialogFragment() {
        override fun onCreateDialog(savedInstanceState: Bundle?): AlertDialog {
            val (title, description, url) = resources.getTextArray(requireArguments().getInt("card"))
            return AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(description)
                .setNegativeButton(R.string.string_close, null)
                .setPositiveButton(R.string.orion_learn_more) { _, _ ->
                    requireContext().openLinkOrCopy(url.toString())
                }
                .create()
        }
    }

    abstract class SectionsFragment(layout: Int) : Fragment(layout) {
        protected val collapsed = mutableSetOf<String>()

        override fun onSaveInstanceState(outState: Bundle) {
            super.onSaveInstanceState(outState)
            outState.putStringArrayList("collapsed", ArrayList(collapsed))
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            savedInstanceState?.getStringArrayList("collapsed")?.let { collapsed.addAll(it) }
        }

        protected fun section(view: View, headingId: Int, contentId: Int, collapse: Boolean = false) {
            val heading = view.findViewById<TextView>(headingId)
            val content = view.findViewById<View>(contentId)
            val key = resources.getResourceEntryName(contentId)
            if (collapse) collapsed.add(key)
            val icon = TextViewCompat.getCompoundDrawablesRelative(heading)[0]
            val size = heading.context.dpToPixels(24f)
            icon?.setBounds(0, 0, size, size)
            fun update() {
                val visible = key !in collapsed
                content.isVisible = visible
                val arrow = if (visible) R.drawable.about_chevron_up else R.drawable.outline_chevron_down
                val chevron = AppCompatResources.getDrawable(heading.context, arrow)
                chevron?.apply { setBounds(0, 0, intrinsicWidth, intrinsicHeight) }
                TextViewCompat.setCompoundDrawablesRelative(heading, icon, null, chevron, null)
            }
            heading.setOnClickListener {
                if (content.isVisible) collapsed.add(key) else collapsed.remove(key)
                update()
            }
            update()
        }
    }

    class AboutFragment : SectionsFragment(R.layout.app_about_fragment) {
        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            val header = view.findViewById<FrameLayout>(R.id.about_header)
            if (header.context.theme.resolveAttribute(R.attr.orionSkyBackground, TypedValue(), true)) {
                header.removeAllViews()
                header.addView(OrionChartView(header.context) { card ->
                    StarDialog().apply { arguments = bundleOf("card" to card) }
                        .show(childFragmentManager, "star")
                })
            } else {
                header.findViewById<TextView>(R.id.about_version_name).text =
                    getString(R.string.app_name) + " " + getString(R.string.versionName)
            }

            view.link(R.id.project_ino_1, repository)
            view.link(R.id.project_ino_2, "$repository/issues")
            view.link(R.id.discussions, "$repository/discussions")
            view.link(R.id.discussions_ru, "https://4pda.to/forum/index.php?showtopic=362925")
            view.link(R.id.about_email, email)
            view.findViewById<View>(R.id.about_contribute).setOnClickListener {
                requireActivity().findViewById<ViewPager>(R.id.viewpager).currentItem = CONTRIBUTION_TAB
            }
            view.link(R.id.missing_contributor, email)
            view.link(R.id.missing_translator, email)

            view.findViewById<TextView>(R.id.translator_credits).text = resources.translatorCredits()
            view.findViewById<LinearLayout>(R.id.artwork_credits).addArtworkCredits(collapsed)
            section(view, R.id.project_heading, R.id.project_section)
            section(view, R.id.translator_heading, R.id.translation_section)
            section(view, R.id.libraries_heading, R.id.about_libraries)
            section(view, R.id.artwork_heading, R.id.artwork_section)
        }
    }

    class ContributionFragment : Fragment(R.layout.app_contribution_fragment) {
        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            view.bindHeader(R.string.file_manager_contribution, R.drawable.orion_constellation)
            val issues = "$repository/issues"
            val byVotes = android.net.Uri.encode("is:issue is:open sort:reactions-+1-desc")
            view.link(R.id.contribution_vote, "$issues?q=$byVotes")
            view.link(R.id.contribution_feature, "$issues/new?template=feature_request.md")
            view.link(R.id.contribution_report_bug, issues)
            view.link(R.id.contribution_discuss, "$repository/discussions")
            view.link(R.id.contribution_do_translation, "$repository/wiki/Translations")
            view.link(R.id.contribution_design, "$repository/discussions/categories/ideas")
            view.link(R.id.contribution_code, "$repository#setting-up-build-and-working-environment")
            view.link(R.id.contribution_star, repository)
            view.link(R.id.contribution_review, "https://play.google.com/store/apps/details?id=universe.constellation.orion.viewer")

            if (isSurveyActive()) {
                showSurveyCard(view)
            }
            view.useSafeLinks()
        }
    }

    @SuppressLint("MissingSuperCall")
    override fun onCreate(savedInstanceState: Bundle?) {
        onOrionCreate(savedInstanceState, R.layout.app_help_activity, displayHomeAsUpEnabled = true)
        supportActionBar?.setDisplayShowTitleEnabled(false)
        initHelpScreen()
        chooseTab(intent)
    }

    private fun initHelpScreen() {
        val pagerAdapter = HelpSimplePagerAdapter(supportFragmentManager)
        val viewPager = findViewById<ViewPager>(R.id.viewpager)
        viewPager.adapter = pagerAdapter
        val tabLayout = findViewById<View>(R.id.sliding_tabs) as TabLayout
        tabLayout.setupWithViewPager(viewPager)

        val help = tabLayout.getTabAt(0)
        help?.setIcon(R.drawable.new_help)
        help?.setContentDescription(R.string.menu_help_text)

        val about = tabLayout.getTabAt(1)
        about?.setIcon(R.drawable.new_info)
        about?.setContentDescription(R.string.menu_about_text)

        tabLayout.getTabAt(CONTRIBUTION_TAB)?.let { tab ->
            tab.setContentDescription(R.string.file_manager_contribution)
            globalOptions.OPENED_SURVEY.observe(this) { tab.setIcon(contributionTabIcon(this, it)) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        chooseTab(intent)
    }

    private fun chooseTab(intent: Intent?) {
        val index = when {
            intent?.getBooleanExtra(OPEN_CONTRIBUTION_TAB, false) == true -> CONTRIBUTION_TAB
            intent?.getBooleanExtra(OPEN_ABOUT_TAB, false) == true -> 1
            else -> 0
        }
        findViewById<ViewPager>(R.id.viewpager).setCurrentItem(index, false)
    }

    companion object {
        private const val repository = "https://github.com/max-kammerer/orion-viewer"
        private const val email = "mailto:mikhael.bogdanov+orion@gmail.com"

        private const val CONTRIBUTION_TAB = 2
        const val OPEN_CONTRIBUTION_TAB = "OPEN_CONTRIBUTION"
        const val OPEN_ABOUT_TAB = "OPEN_ABOUT"

        private val surveyEndDate = GregorianCalendar(2026, Calendar.NOVEMBER, 30).time

        fun isSurveyActive(): Boolean = Date().before(surveyEndDate)

        /**
         * With a "!" while the survey is on and its link hasn't been opened yet ([openedSurvey] is
         * the key of the last one opened): the invitation is on this tab only.
         */
        fun contributionTabIcon(context: Context, openedSurvey: String): Int =
            if (isSurveyActive() && openedSurvey != context.getString(R.string.survey_key)) R.drawable.contribution_survey
            else R.drawable.contribution
    }

}

private fun TableLayout.showDefaultTapZones() {
    val palette = context.obtainStyledAttributes(
        intArrayOf(android.R.attr.textColorPrimary, androidx.appcompat.R.attr.colorAccent)
    )
    val ink = palette.getColor(0, 0)
    val accent = palette.getColor(1, ink)
    palette.recycle()

    val gap = context.dpToPixels(2f)
    repeat(3) { row ->
        val line = TableRow(context)
        repeat(3) { column ->
            val action = Action.getAction(OrionTapActivity.getDefaultAction(row, column, false))
            val icon = when (action) {
                Action.PREV -> R.drawable.new_back
                Action.NEXT -> R.drawable.new_forward
                else -> R.drawable.about_menu
            }
            val color = if (action == Action.PREV) ink else accent
            val tile = GradientDrawable().apply {
                cornerRadius = context.dpToPixels(5f).toFloat()
                setColor(ColorUtils.setAlphaComponent(color, if (action == Action.PREV) 16 else 36))
                if (action == Action.MENU) setStroke(context.dpToPixels(1f).coerceAtLeast(1), accent)
            }
            val cell = AppCompatImageView(context).apply {
                contentDescription = context.getString(action.nameRes)
                setImageResource(icon)
                setColorFilter(color)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val inset = context.dpToPixels(6f)
                setPadding(0, inset, 0, inset)
                ViewCompat.setBackground(this, tile)
            }
            line.addView(cell, TableRow.LayoutParams(context.dpToPixels(78f), context.dpToPixels(34f)).apply {
                setMargins(gap, gap, gap, gap)
            })
        }
        addView(line)
    }
}

private fun View.link(id: Int, url: String) {
    findViewById<View>(id).setOnClickListener { it.context.openLinkOrCopy(url) }
}

private fun View.bindHeader(title: Int, illustration: Int) {
    findViewById<TextView>(R.id.help_title).setText(title)
    val image = findViewById<ImageView>(R.id.help_illustration)
    val sky = TypedValue()
    if (context.theme.resolveAttribute(R.attr.orionSkyBackground, sky, true)) {
        findViewById<View>(R.id.help_header).setBackgroundResource(sky.resourceId)
        findViewById<ImageView>(R.id.help_sky).setImageResource(R.drawable.orion_sky_grid)
        image.setImageResource(illustration)
    } else {
        image.isVisible = false
    }
}

/**
 * The survey invitation: a card with a button while the survey hasn't been opened, then a
 * thank-you with a link to open it again. Follows the stored key, so it switches at the click.
 */
private fun OrionHelpActivity.ContributionFragment.showSurveyCard(view: View) {
    val activity = requireActivity() as OrionBaseActivity
    val key = getString(R.string.survey_key)
    val card = view.findViewById<View>(R.id.survey_card)
    card.background = surveyCardBackground(card)
    card.visibility = View.VISIBLE

    val open = View.OnClickListener {
        activity.globalOptions.saveStringProperty(activity.globalOptions.OPENED_SURVEY.key, key)
        activity.openLinkOrCopy("https://docs.google.com/forms/d/e/$key/viewform?usp=sf_link")
    }
    val title = view.findViewById<TextView>(R.id.survey_title)
    val description = view.findViewById<View>(R.id.survey_text)
    val purpose = view.findViewById<View>(R.id.survey_purpose)
    val take = view.findViewById<View>(R.id.survey_take).apply { setOnClickListener(open) }
    val reopen = view.findViewById<TextView>(R.id.survey_reopen).apply {
        val link = SpannableStringBuilder(text)
        link.setSpan(object : ClickableSpan() {
            override fun onClick(widget: View) = open.onClick(widget)
        }, 0, link.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        this.text = link
        movementMethod = LinkMovementMethod.getInstance()
    }

    activity.globalOptions.OPENED_SURVEY.observe(viewLifecycleOwner) { opened ->
        val done = opened == key
        title.setText(if (done) R.string.survey_thanks else R.string.survey_title)
        description.visibility = if (done) View.GONE else View.VISIBLE
        purpose.visibility = if (done) View.GONE else View.VISIBLE
        take.visibility = if (done) View.GONE else View.VISIBLE
        reopen.visibility = if (done) View.VISIBLE else View.GONE
    }
}

/* Built in code: a shape in xml can't take a theme color on Android 4. */
private fun surveyCardBackground(card: View): GradientDrawable {
    val value = TypedValue()
    card.context.theme.resolveAttribute(androidx.appcompat.R.attr.colorAccent, value, true)
    val accent = value.data
    val density = card.resources.displayMetrics.density
    return GradientDrawable().apply {
        cornerRadius = 8 * density
        setStroke((1.5f * density).toInt().coerceAtLeast(1), accent)
        setColor((accent and 0x00ffffff) or 0x1f000000)
    }
}

internal class HelpSimplePagerAdapter(fm: androidx.fragment.app.FragmentManager) : FragmentStatePagerAdapter(fm) {

    private val fragments: MutableList<Fragment> = arrayListOf(OrionHelpActivity.InfoFragment(), OrionHelpActivity.AboutFragment(), OrionHelpActivity.ContributionFragment())

    override fun getItem(i: Int): Fragment {
        return fragments[i]
    }

    override fun getCount(): Int {
        return fragments.size
    }
}
