package io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel

/**
 * 群助手二级页条目的官方左滑菜单适配接口。
 *
 * 国内版与 Play 版分别由 CnGroupAssistantSwipeMenu / PlayGroupAssistantSwipeMenu 实现，
 * 不允许用同一个实现同时适配两个版本。
 */
interface GroupAssistantSwipeMenu {

    /** 用官方左滑容器包装模块自己的条目 View，返回真正交给 RecyclerView 的 itemView。 */
    fun wrapItemView(contentView: View): View

    /** 绑定条目的会话与位置，并按官方逻辑刷新菜单文案和图标。 */
    fun bind(
            container: View,
            model: ChatInfoModel,
            position: Int,
            onSwipeAction: (ChatInfoModel, Boolean) -> Unit
    )

    /** 在 RecyclerView 上挂载一次性触摸监听，检测官方左滑容器的阈值触发。 */
    fun attachToRecyclerView(recyclerView: RecyclerView)
}
