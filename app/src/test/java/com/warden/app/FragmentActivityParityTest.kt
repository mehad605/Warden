package com.warden.app

import android.app.Application
import android.content.Context
import android.content.DialogInterface
import android.os.Looper
import android.widget.CheckBox
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.warden.app.feature.blocker.ui.KeywordBlockerFragment
import com.warden.app.ui.activity.FragmentActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * UI smoke & parity tests locking in C1 (first-launch disclaimer dialog and fragment mounting).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class FragmentActivityParityTest {
    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app
            .getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun awaitMainLooper(waitMs: Long = 100L) {
        Thread.sleep(waitMs)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun c1_firstLaunchShowsDisclaimerAndExitFinishesActivity() {
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).setup()
        awaitMainLooper()

        val dialog =
            requireNotNull(ShadowDialog.getLatestDialog() as? AlertDialog) {
                "Disclaimer dialog must be displayed on first launch"
            }
        assertTrue(dialog.isShowing)

        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Clicking Exit must finish the activity", controller.get().isFinishing)
        val agreed = app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).getBoolean("agreed_to_terms", false)
        assertFalse(agreed)
    }

    @Test
    fun c1_firstLaunchAgreeRequiresCheckboxPersistsPreferenceAndMountsDashboardFragment() {
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).setup()
        awaitMainLooper()

        val dialog = requireNotNull(ShadowDialog.getLatestDialog() as? AlertDialog)
        val agreeButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
        val checkbox = requireNotNull(dialog.findViewById<CheckBox>(R.id.cb_accept_legal))
        assertFalse("Agree button must remain disabled until consent box is checked", agreeButton.isEnabled)

        checkbox.isChecked = true
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Checking consent box must enable Agree button", agreeButton.isEnabled)

        agreeButton.performClick()
        awaitMainLooper()

        val prefs = app.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        assertTrue("Clicking Agree must persist agreed_to_terms", prefs.getBoolean("agreed_to_terms", false))
        assertEquals(
            "Clicking Agree must persist current legal_consent_version",
            FragmentActivity.CURRENT_LEGAL_VERSION,
            prefs.getInt("legal_consent_version", 0),
        )
        val mounted = controller.get().supportFragmentManager.findFragmentById(R.id.fragment_holder)
        assertTrue("Dashboard fragment must be mounted after agreement", mounted is KeywordBlockerFragment)
    }

    @Test
    fun c1_returningUserWithCurrentLegalVersionSkipsDialogAndMountsDashboardDirectly() {
        app
            .getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("agreed_to_terms", true)
            .putInt("legal_consent_version", FragmentActivity.CURRENT_LEGAL_VERSION)
            .commit()

        val controller = Robolectric.buildActivity(FragmentActivity::class.java).setup()
        awaitMainLooper()

        assertNull("Consent dialog must not show for returning user on current version", ShadowDialog.getLatestDialog())
        val mounted = controller.get().supportFragmentManager.findFragmentById(R.id.fragment_holder)
        assertTrue("Dashboard fragment must mount immediately", mounted is KeywordBlockerFragment)
    }
}
