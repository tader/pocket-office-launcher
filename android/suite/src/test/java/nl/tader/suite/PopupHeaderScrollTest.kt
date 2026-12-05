package nl.tader.suite

import android.view.View
import android.widget.LinearLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.app.Activity

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class PopupHeaderScrollTest {
 @Test fun crowdedControlsLeaveSpaceForTranscriptAndComposer(){
  val activity=Robolectric.buildActivity(Activity::class.java).setup().get();val screen=activity.resources.displayMetrics.heightPixels
  val popupHeight=(screen*.84f).toInt();val root=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
  val header=PopupHeaderScroll(activity);header.addView(View(activity).apply{minimumHeight=screen});root.addView(header,LinearLayout.LayoutParams(-1,-2))
  val transcript=View(activity);root.addView(transcript,LinearLayout.LayoutParams(-1,0,1f))
  val composer=View(activity);val composerHeight=(40*activity.resources.displayMetrics.density).toInt();root.addView(composer,LinearLayout.LayoutParams(-1,composerHeight))
  root.measure(View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(popupHeight,View.MeasureSpec.EXACTLY));root.layout(0,0,1000,popupHeight)
  assertTrue(header.measuredHeight <= (popupHeight*.46f).toInt());assertTrue("transcript retains space",transcript.measuredHeight>0);assertEquals(composerHeight,composer.measuredHeight);assertTrue(composer.bottom<=popupHeight)
 }
}
