package io.github.hurleywong.lizhi

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.*
import kotlin.random.Random

val Paper = Color(0xfff7f1e7)
val Ember = Color(0xffff8255)
val Dusk = Color(0xffa6a39e)
val Night = Color(0xff111110)
val Panel = Color(0xff21211f)
val Mono = FontFamily.Monospace

// Original screen-print motifs. Coordinates are relative to the height of a sleeve.
private class Ink(val base: Color, val light: Color, val shade: Color)
private val inks = listOf(
    Ink(Color(0xffe96236), Color(0xffffd594), Color(0xff262022)),
    Ink(Color(0xff416b80), Color(0xfff0d6ac), Color(0xff13232f)),
    Ink(Color(0xffd8bb83), Color(0xffbd4936), Color(0xff2c2826)),
    Ink(Color(0xff294776), Color(0xfff5b951), Color(0xff111d35)),
    Ink(Color(0xff8bafa1), Color(0xffffe6ab), Color(0xff123c3c)),
    Ink(Color(0xffa33730), Color(0xffffc98a), Color(0xff251c24)),
    Ink(Color(0xffc0a1a3), Color(0xffffecce), Color(0xff483451)),
    Ink(Color(0xff837344), Color(0xfff6d380), Color(0xff29271e)),
    Ink(Color(0xff955543), Color(0xffffbd93), Color(0xff301b21))
)
private fun seed(title: String) = listOf("我爱南京","1701","这个世界会好吗","梵高先生",
    "你好，郑州","被禁忌的游戏","F","在每一条伤心的应天大街上","8","108个关键词",
    "北京不插电","看见","io","家","Imagine-2011","勾三搭四","动静","电声与管弦乐",
    "电声与管弦乐II","工体东路没有人","二零零九年十月十六日事件","我们也爱南京",
    "广场合集","零碎").indexOf(title).takeIf { it >= 0 } ?: Math.floorMod(title.hashCode(), 24)

fun tintFor(title: String) = inks[seed(title) % inks.size].base

@Composable
fun Cover(title: String, modifier: Modifier = Modifier, print: Boolean = true, wide: Boolean = false) {
    val index = seed(title)
    val ink = inks[index % inks.size]
    Box(modifier) {
        Canvas(Modifier.matchParentSize()) {
            val h = size.height / 1000f
            val w = size.width / h
            val rng = Random(index + 714)
            val (bg, sun, fg) = Triple(ink.base, ink.light, ink.shade)
            val cx = w * if (wide) .75f else .64f
            drawRect(Brush.verticalGradient(listOf(bg, lerp(bg, sun, .31f))))
            scale(h, h, Offset.Zero) {
                fun line(c: Color, x: Float, y: Float, a: Float, b: Float, s: Float = 4f) =
                    drawLine(c, Offset(x, y), Offset(a, b), s)
                fun rect(c: Color, x: Float, y: Float, a: Float, b: Float) =
                    drawRect(c, Offset(x,y), Size(a,b))
                fun city(y: Float, color: Color, max: Int) {
                    var x = -30f
                    while (x < w) {
                        val bw = rng.nextInt(18,90).toFloat()
                        val bh = rng.nextInt(16,max).toFloat()
                        rect(color, x, y-bh, bw, bh+3)
                        if (rng.nextBoolean()) line(color,x+8,y-bh,x+8,y-bh-25,3f)
                        x += bw - 1
                    }
                }
                fun hills(y: Float, c: Color, amplitude: Float) {
                    val path = Path().apply {
                        moveTo(0f, 1000f)
                        var x = 0f
                        while (x < w+20) {
                            lineTo(x, y + sin(x/139 + index)*amplitude + cos(x/61)*amplitude/4 + rng.nextFloat()*14)
                            x += 14f
                        }
                        lineTo(w, 1000f)
                        close()
                    }
                    drawPath(path,c)
                }
                when (index % 6) {
                    0 -> {
                        drawCircle(sun, 218f, Offset(cx, 438f))
                        hills(570f, fg.copy(.14f), 46f)
                        city(640f, lerp(bg,fg,.44f), 118)
                        rect(lerp(bg,fg,.37f), 0f, 639f, w, 370f)
                        repeat(115) {
                            val x = cx + (rng.nextFloat()-.5f)*465
                            rect(sun.copy(.56f), x, 640+rng.nextFloat()*359,rng.nextFloat()*94,3f)
                        }
                        // Double-deck truss bridge and its reflection
                        val by = 601f
                        for (i in -2..(w/240).toInt()+1) {
                            val x = cx-150+i*240
                            rect(fg, x-8, by, 22f, 193f)
                            rect(fg, x-14, by+175, 34f, 18f)
                            rect(fg.copy(.3f), x-6, by+193, 20f, 145f)
                            for (b in 0..3) {
                                val left = x+b*60
                                line(fg,left,by,left+30,by-57,8f)
                                line(fg,left+30,by-57,left+60,by,8f)
                            }
                            line(fg, x, by-56,x,by-118,5f)
                            line(fg, x, by-118,x+19,by-118,5f)
                        }
                        line(fg,0f,by,w,by,23f)
                        line(fg,0f,by-57,w,by-57,14f)
                        repeat(160) {
                            rect(fg.copy(.48f),rng.nextFloat()*w,653+rng.nextFloat()*346,rng.nextFloat()*110,3f)
                        }
                        hills(947f,fg,42f)
                    }
                    1 -> {
                        drawCircle(sun,146f,Offset(cx,373f))
                        city(805f,fg.copy(.33f),340)
                        rect(fg,0f,804f,w,200f)
                        repeat(6) { i ->
                            val x = w*i/5f-100f
                            val y = 360+rng.nextFloat()*334f
                            rect(fg,x,y,212f,900-y)
                            for (row in 0..8) for (col in 0..4) {
                                if (rng.nextInt(4)==1) rect(sun,x+col*33+22,y+row*47+28,17f,20f)
                            }
                        }
                        line(fg,w*.24f,234f,w*.24f,870f,18f)
                        repeat(4) { i ->
                            val curve = Path().apply {
                                moveTo(-100f, 210f+i*36)
                                quadraticTo(w*.5f,615f+i*15,w+10f,202f+i*58)
                            }
                            drawPath(curve,fg,style=Stroke(5f))
                        }
                    }
                    2 -> {
                        drawCircle(sun, 282f, Offset(cx,478f))
                        repeat(5) { i -> hills(533f+i*108,lerp(bg,fg,.31f+i*.17f),67f-i*9) }
                        repeat(9) {
                            val x = rng.nextFloat()*w
                            val y = 280+rng.nextFloat()*229
                            line(fg,x-22,y-9,x,y,5f)
                            line(fg,x,y,x+19,y-12,5f)
                        }
                    }
                    3 -> {
                        repeat(80) {
                            val p = Offset(rng.nextFloat()*w, rng.nextFloat()*730)
                            drawCircle(sun, rng.nextFloat()*6+2,p)
                        }
                        repeat(14) { i ->
                            drawCircle(sun.copy(.74f),82f+i*13,Offset(cx,369f),style=Stroke(4f))
                        }
                        drawCircle(sun,88f,Offset(cx,369f))
                        repeat(9) {
                            val x = rng.nextFloat()*w
                            val y = 648+rng.nextFloat()*99
                            drawCircle(fg, 70f,Offset(x,y))
                            rect(fg,x-9,y,18f,346f)
                        }
                        hills(816f,fg,44f)
                    }
                    4 -> {
                        drawCircle(sun, 161f, Offset(cx,420f))
                        hills(628f,lerp(bg,fg,.39f),44f)
                        hills(700f,fg,33f)
                        for (i in -4..4) line(bg,cx,680f,cx+i*w/5,1030f,10f)
                        repeat(11) { i ->
                            val k = i/10f
                            line(sun,0f,700+299*k*k,w,700+299*k*k,k*10)
                        }
                        repeat(5) { i ->
                            val x = w*.09f+i*98
                            val y = 164f+i*107
                            line(fg,x,y,x,780f,17f-2*i)
                            line(fg,x-72+i*11,y+50,x+72-i*11,y+50,12f-2*i)
                        }
                    }
                    else -> {
                        repeat(12) { i ->
                            drawCircle(fg, 600f-i*33,Offset(w*.55f,877f),style=Stroke(16f))
                        }
                        drawCircle(fg,212f,Offset(w*.55f,877f))
                        drawCircle(sun,36f,Offset(w*.55f,877f))
                    }
                }
                repeat(950) {
                    rect(if (it%2==0) Color.White.copy(.18f) else Color.Black.copy(.13f),
                        rng.nextFloat()*w, rng.nextFloat()*1000, rng.nextFloat()*6+1, 2f)
                }
            }
        }
        if (print) {
            Column(Modifier.padding(if (wide) 22.dp else 14.dp).fillMaxWidth(if (wide) .65f else 1f)) {
                val text = if (index % 9 in listOf(2,4,6,0)) ink.shade else Paper
                Text("LI ZHI     /     " + (index+1).toString().padStart(2,'0'), color = text,
                    fontSize = if (wide) 11.sp else 9.sp, fontFamily = Mono, letterSpacing = 1.sp)
                Spacer(Modifier.height(5.dp))
                Text(title, fontWeight = FontWeight.Bold, color = text, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = if (wide) 30.sp else if (title.length > 7) 15.sp else 21.sp,
                    lineHeight = if (wide) 36.sp else 23.sp, letterSpacing = 1.sp)
            }
        }
    }
}
