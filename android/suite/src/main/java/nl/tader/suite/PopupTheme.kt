package nl.tader.suite

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import android.widget.Spinner
import nl.tader.toolkit.UiStyle

/** Styles only the popup's own controls; it never visits the underlying app. */
internal fun applyPopupTheme(root:View){
 val t=UiStyle.current();val density=root.resources.displayMetrics.density
 fun dp(n:Int)=(n*density+.5f).toInt().coerceAtLeast(1)
 fun shape(fill:Int,border:Int)=GradientDrawable().apply{setColor(fill);setStroke(dp(1),border);cornerRadius=dp(3).toFloat()}
 fun controlBackground()=StateListDrawable().apply{
  addState(intArrayOf(android.R.attr.state_focused),shape(t.selection,t.accent))
  addState(intArrayOf(android.R.attr.state_pressed),shape(t.selection,t.ink))
  addState(intArrayOf(),shape(t.surface,t.border))
 }
 fun visit(v:View){
  when(v.tag){"popup-root"->v.background=shape(t.paper,t.ink);"popup-surface"->v.setBackgroundColor(t.surface);"popup-message-user"->v.background=shape(t.selection,t.selection);"popup-message-agent"->v.background=shape(t.surface,t.surface);"popup-paper"->v.background=shape(t.paper,t.border)}
  when(v){
   is CompoundButton->{v.setTextColor(t.ink);v.buttonTintList=ColorStateList.valueOf(t.accent)}
   is Button->{if(v.tag !in setOf("context-new","context-close","context-send","context-open-agent")){v.textSize=12f;v.minHeight=dp(48);v.minimumHeight=dp(48);v.minWidth=dp(48);v.minimumWidth=dp(48);v.setPadding(dp(8),dp(2),dp(8),dp(2));v.isAllCaps=false};v.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(t.disabled,t.ink)));v.background=controlBackground();v.stateListAnimator=null}
   is Spinner->v.backgroundTintList=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(t.disabled,t.ink))
   is EditText->{v.setTextColor(t.ink);v.setHintTextColor(t.muted);v.backgroundTintList=ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused),intArrayOf()),intArrayOf(t.accent,t.muted))}
   is TextView->v.setTextColor(t.ink)
  }
  if(v is ViewGroup)for(i in 0 until v.childCount)visit(v.getChildAt(i))
 }
 visit(root)
}
