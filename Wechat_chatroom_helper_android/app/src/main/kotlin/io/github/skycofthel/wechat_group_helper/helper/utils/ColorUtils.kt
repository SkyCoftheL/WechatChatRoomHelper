package io.github.skycofthel.wechat_group_helper.helper.utils

import android.graphics.Color

/**
 * Created by zhudo on 2017/12/2.
 */
object ColorUtils {

    fun getColorInt(colorString: CharSequence): Int {
        return Color.parseColor("#$colorString")
    }
}