package nl.tader.suite

import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27])
class GlobalDrawerTest {
    @Test fun drawerOpensWithFixedAppsRailAndScrollableItems() {
        val service = Robolectric.buildService(GlobalAltAccessibilityService::class.java).create().get()
        val show = service.javaClass.getDeclaredMethod("showDrawer").apply { isAccessible = true }
        show.invoke(service)
        val field = service.javaClass.getDeclaredField("drawer").apply { isAccessible = true }
        val layer = field.get(service) as FrameLayout
        val panel = layer.getChildAt(0) as LinearLayout
        assertEquals(2, panel.childCount)
        assertTrue(panel.getChildAt(1) is HorizontalScrollView)
        assertSame(panel, panel.getChildAt(0).parent)
        assertSame(panel, panel.getChildAt(1).parent)
        service.onDestroy()
    }
}
