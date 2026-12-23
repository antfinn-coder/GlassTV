package com.glasstv.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable

data class AppInfo(
    val label: String,
    val packageName: String,
    val icon: Drawable,
    val dominantColor: Int
)

object AppRepository {

    fun loadLaunchableApps(context: Context, hiddenPackages: Set<String>): List<AppInfo> {
        val pm = context.packageManager
        val resultMap = LinkedHashMap<String, AppInfo>()

        val tvIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val tvResolves = pm.queryIntentActivities(tvIntent, 0)

        val mobileIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val mobileResolves = pm.queryIntentActivities(mobileIntent, 0)

        for (ri in (tvResolves + mobileResolves)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == context.packageName || hiddenPackages.contains(pkg) || resultMap.containsKey(pkg)) {
                continue
            }
            val label = ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
            val component = ComponentName(pkg, ri.activityInfo.name)
            val drawable = try {
                pm.getApplicationBanner(pkg)
                    ?: pm.getActivityBanner(component)
                    ?: ri.loadIcon(pm)
            } catch (_: Exception) {
                ri.loadIcon(pm)
            }
            val glowColor = extractDominantColor(drawable)
            resultMap[pkg] = AppInfo(
                label = label,
                packageName = pkg,
                icon = drawable,
                dominantColor = glowColor
            )
        }

        return resultMap.values.sortedBy { it.label.lowercase() }
    }

    private fun extractDominantColor(drawable: Drawable): Int {
        return try {
            val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, 24, 24)
            drawable.draw(canvas)

            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0L

            for (x in 2 until 22) {
                for (y in 2 until 22) {
                    val pixel = bmp.getPixel(x, y)
                    val alpha = Color.alpha(pixel)
                    if (alpha < 180) continue
                    val r = Color.red(pixel)
                    val g = Color.green(pixel)
                    val b = Color.blue(pixel)
                    val brightness = (r + g + b) / 3
                    if (brightness in 25..235) {
                        rSum += r
                        gSum += g
                        bSum += b
                        count++
                    }
                }
            }
            bmp.recycle()
            if (count > 0) {
                Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
            } else {
                Color.parseColor("#38BDF8")
            }
        } catch (_: Exception) {
            Color.parseColor("#38BDF8")
        }
    }
}
