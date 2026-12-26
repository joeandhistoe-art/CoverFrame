package ie.min.coverframe

import android.content.Context
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import java.io.File

object Pictures {
    fun file(context: Context) = File(context.applicationContext.filesDir, "cover_image")

    fun load(context: Context): Drawable? = runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file(context))) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 2400) {
                decoder.setTargetSize(
                    info.size.width * 2400 / longest,
                    info.size.height * 2400 / longest
                )
            }
        }.also {
            if (it is AnimatedImageDrawable) {
                it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                it.start()
            }
        }
    }.getOrNull()

    fun view(context: Context) = ImageView(context).apply {
        setBackgroundColor(Color.BLACK)
        val fill = context.applicationContext
            .getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getBoolean("fill", true)
        scaleType = if (fill) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        setImageDrawable(load(context))
    }
}
