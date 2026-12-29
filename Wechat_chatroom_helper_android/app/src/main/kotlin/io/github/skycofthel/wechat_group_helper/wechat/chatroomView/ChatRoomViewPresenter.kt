package io.github.skycofthel.wechat_group_helper.wechat.chatroomView

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.PageType
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo

/**
 * Created by Mr.Zdy on 2017/8/25.
 */

class ChatRoomViewPresenter(mContext: Context) : ChatRoomContract.Presenter {


    private var isStarted = false
    override val presenterView: ViewGroup
    override lateinit var originAdapter: Any

    val isShowing: Boolean get() = mView.isShowing


    private val mView: ChatRoomContract.View

    init {
        presenterView = FrameLayout(mContext).also {
            it.layoutParams = ViewGroup.LayoutParams(ViewGroup
                    .LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        mView = ChatRoomView(mContext, presenterView)
        mView.setPresenter(this)
    }

    fun setAdapter(mAdapter: Any) {
        this.originAdapter = mAdapter
    }

    override fun refreshList(isForce: Boolean, data: Any?) {
        mView.refreshList(isForce, data)
    }

    override fun show() {
        LogUtils.log("TrackHelperCan'tOpen, ChatRoomViewPresenter -> show, mView = ${mView}")
        mView.show()
        RuntimeInfo.currentPage = PageType.CHAT_ROOMS
    }

    override fun dismiss() {
        mView.dismiss()
    }

    override fun start() {
        // 先完成 mView.init()，确保 mAdapter 已经创建；否则 isStarted 为 true 时读取
        // getCurrentData() 会访问尚未初始化的 mAdapter，后台消息一多就容易偶发崩溃。
        mView.init()
        isStarted = true
    }

    override fun isStarted() = isStarted

    override fun getCurrentData(): ArrayList<ChatInfoModel> {
        return mView.getCurrentData()
    }
}
