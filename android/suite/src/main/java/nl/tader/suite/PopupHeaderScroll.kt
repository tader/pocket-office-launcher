package nl.tader.suite

import android.content.Context
import android.view.View
import android.widget.ScrollView

/** Bound secondary controls so the transcript and composer retain space in landscape. */
internal class PopupHeaderScroll(context:Context):ScrollView(context) {
 override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
  val limit=(resources.displayMetrics.heightPixels*.84f*.45f).toInt().coerceAtLeast(1)
  val requested=View.MeasureSpec.getSize(heightMeasureSpec)
  val cap=if(View.MeasureSpec.getMode(heightMeasureSpec)==View.MeasureSpec.UNSPECIFIED)limit else minOf(limit,requested)
  super.onMeasure(widthMeasureSpec,View.MeasureSpec.makeMeasureSpec(cap,View.MeasureSpec.AT_MOST))
 }
}
