package nl.tader.suite

/** Keep the entire popup, including its composer, inside the current usable display. */
internal fun popupWindowBounds(screen:Int,top:Int,bottom:Int,desired:Int):Pair<Int,Int> {
 val available=(screen-top-bottom).coerceAtLeast(1)
 val height=desired.coerceIn(1,available)
 return top+(available-height)/2 to height
}
