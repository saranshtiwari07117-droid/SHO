package com.neural.trigger.sho.custom

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.min

/** Lightweight, on-device image scanner. It does not capture the live display. */
object PixelAccessibilityScanner {
    data class Detection(val left:Int, val top:Int, val right:Int, val bottom:Int, val pixels:Int, val score:Int)
    data class Report(val width:Int, val height:Int, val detections:List<Detection>, val scannedPixels:Int)
    private val targets = arrayOf(
        intArrayOf(210,35,35,48), intArrayOf(220,110,30,45), intArrayOf(235,210,50,38),
        intArrayOf(238,238,238,26), intArrayOf(190,40,160,42), intArrayOf(40,190,210,40),
        intArrayOf(195,140,110,36)
    )
    fun scan(source: Bitmap): Report {
        val scale = min(1f, 420f / max(1, source.height))
        val w=max(1,(source.width*scale).toInt()); val h=max(1,(source.height*scale).toInt())
        val bmp=Bitmap.createScaledBitmap(source,w,h,true)
        val pixels=IntArray(w*h); bmp.getPixels(pixels,0,w,0,0,w,h)
        val mask=BooleanArray(pixels.size)
        for (i in pixels.indices) {
            val x=i%w
            if (x < (w*0.36f).toInt()) continue
            val c=pixels[i]; val r=(c shr 16) and 255; val g=(c shr 8) and 255; val b=c and 255
            mask[i]=targets.any { t ->
                val dr=r-t[0]; val dg=g-t[1]; val db=b-t[2]
                dr*dr+dg*dg+db*db <= t[3]*t[3]
            }
        }
        val seen=BooleanArray(mask.size); val queue=IntArray(mask.size); val found=ArrayList<Detection>()
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var head=0; var tail=0; queue[tail++]=start; seen[start]=true
            var left=w; var right=0; var top=h; var bottom=0; var count=0
            while(head<tail) {
                val at=queue[head++]; val x=at%w; val y=at/w; count++
                left=min(left,x); right=max(right,x); top=min(top,y); bottom=max(bottom,y)
                for(dy in -1..1) for(dx in -1..1) {
                    if(dx==0 && dy==0) continue
                    val nx=x+dx; val ny=y+dy
                    if(nx !in 0 until w || ny !in 0 until h) continue
                    val ni=ny*w+nx
                    if(mask[ni] && !seen[ni]) { seen[ni]=true; queue[tail++]=ni }
                }
            }
            val bw=right-left+1; val bh=bottom-top+1; val aspect=bh.toFloat()/max(1,bw)
            if(count>=14 && count<=28000 && aspect in 0.70f..3.60f && bh.toFloat()/h in 0.016f..0.52f) {
                val fill=count.toFloat()/(bw*bh).coerceAtLeast(1)
                val score=(100*(0.55f*min(1f,fill/0.45f)+0.45f*min(1f,aspect/1.6f))).toInt().coerceIn(0,100)
                found += Detection(left,top,right,bottom,count,score)
            }
        }
        bmp.recycle()
        return Report(w,h,found.sortedByDescending { it.score }.take(20),pixels.size)
    }
}
