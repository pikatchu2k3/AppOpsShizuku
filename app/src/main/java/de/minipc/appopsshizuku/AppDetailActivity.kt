package de.minipc.appopsshizuku

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MenuItem
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.viewpager2.adapter.FragmentStateAdapter
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import de.minipc.appopsshizuku.appops.DesignSettings

/**
 * App-Detailseite mit drei Reitern: Berechtigungen / Verhalten / Tarnung.
 * Einstieg aus der App-Liste (frueher AppOpsActivity, entfernt).
 */
class AppDetailActivity : AppCompatActivity() {

    companion object {
        /** Gleicher Schluessel wie ComponentsActivity ("pkg"). */
        const val EXTRA_PACKAGE = "pkg"

        /** Optionaler Start-Reiter (0=Berechtigungen, 1=Verhalten, 2=Tarnung, 3=Netz & Tracker). */
        const val EXTRA_TAB = "tab"

        /** Reiter-Index "Tarnung" (fuer die Fortschritts-Notification des StealthPatchService). */
        const val TAB_STEALTH = 2
        const val TAB_BEHAVIOR = 1
        const val TAB_NET = 3

        private val TAB_TITLES = intArrayOf(
            R.string.tab_permissions, R.string.tab_behavior, R.string.tab_stealth, R.string.tab_net
        )
    }

    private lateinit var packageName: String

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        DesignSettings.applyDynamicColorsIfEnabled(this)
        setContentView(R.layout.activity_app_detail)
        de.minipc.appopsshizuku.ui.SpaceScreen.apply(this)

        // Edge-to-Edge (siehe MainActivity): Systemleisten-Abstaende als Padding,
        // damit Toolbar/Tabs nicht unter der Statusleiste verschwinden.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootLayout)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(left = bars.left, top = bars.top, right = bars.right, bottom = bars.bottom)
            insets
        }

        findViewById<MaterialToolbar>(R.id.toolbar).let { toolbar ->
            setSupportActionBar(toolbar)
            supportActionBar?.setDisplayHomeAsUpEnabled(true)
            supportActionBar?.setDisplayShowTitleEnabled(true)
        }

        packageName = intent.getStringExtra(EXTRA_PACKAGE) ?: run {
            finish()
            return
        }

        supportActionBar?.title = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0))
        } catch (e: PackageManager.NameNotFoundException) {
            packageName
        }

        val pager = findViewById<ViewPager2>(R.id.viewPager)
        pager.adapter = DetailPagerAdapter()
        // Alle Reiter im Speicher halten: Zustand (Backend, Op-Liste) ueberlebt den Wechsel
        pager.offscreenPageLimit = TAB_TITLES.size - 1
        TabLayoutMediator(findViewById<TabLayout>(R.id.tabLayout), pager) { tab, position ->
            tab.setText(TAB_TITLES[position])
        }.attach()

        // Direkt-Sprung zu einem Reiter (z.B. aus der Fortschritts-Notification des
        // StealthPatchService auf den Reiter "Tarnung").
        val startTab = intent.getIntExtra(EXTRA_TAB, -1)
        if (startTab in 0 until TAB_TITLES.size) {
            pager.setCurrentItem(startTab, false)
        }
    }

    override fun onResume() {
        super.onResume()
        // Tarnung: gepatcht (markStealth in StealthFragment). Verhalten/Netz melden ihre Fragmente selbst.
        val patched = getSharedPreferences("stealth", MODE_PRIVATE).getBoolean(packageName, false)
        setTabActive(TAB_STEALTH, patched)
    }

    /**
     * Kleiner Punkt am Reiter, wenn dort etwas vom Normalzustand abweicht (z.B. App gepatcht,
     * Netz gesperrt). So sieht man den Zustand, ohne alle Reiter abzulaufen.
     */
    fun setTabActive(index: Int, active: Boolean) {
        val tab = findViewById<TabLayout>(R.id.tabLayout)?.getTabAt(index) ?: return
        if (active) {
            tab.orCreateBadge.apply {
                clearNumber()
                backgroundColor = com.google.android.material.color.MaterialColors.getColor(
                    findViewById(R.id.tabLayout), androidx.appcompat.R.attr.colorPrimary
                )
                setContentDescriptionNumberless(getString(R.string.tab_active_a11y))
                isVisible = true
            }
        } else {
            tab.removeBadge()
        }
    }

    /** Wechselt den Reiter (z.B. aus "Netz" direkt zum APK-Patch in "Tarnung"). */
    fun showTab(index: Int) {
        if (index in 0 until TAB_TITLES.size) findViewById<ViewPager2>(R.id.viewPager).currentItem = index
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private inner class DetailPagerAdapter : FragmentStateAdapter(this) {
        override fun getItemCount() = TAB_TITLES.size

        override fun createFragment(position: Int): Fragment = when (position) {
            0 -> PermissionsFragment.newInstance(packageName)
            1 -> BehaviorFragment.newInstance(packageName)
            2 -> StealthFragment.newInstance(packageName)
            else -> NetFragment.newInstance(packageName)
        }
    }
}
