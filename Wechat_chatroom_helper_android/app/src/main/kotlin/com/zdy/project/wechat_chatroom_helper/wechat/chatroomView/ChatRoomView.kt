package com.zdy.project.wechat_chatroom_helper.wechat.chatroomView

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.Settings
import android.util.TypedValue
import android.view.*
import android.widget.*
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import cn.bingoogolapple.swipebacklayout.BGASwipeBackLayout2
import cn.bingoogolapple.swipebacklayout.MySwipeBackLayout
import com.zdy.project.wechat_chatroom_helper.LogUtils
import com.zdy.project.wechat_chatroom_helper.PageType
import com.zdy.project.wechat_chatroom_helper.io.AppSaveInfo
import com.zdy.project.wechat_chatroom_helper.io.model.ChatInfoModel
import com.zdy.project.wechat_chatroom_helper.utils.ScreenUtils
import com.zdy.project.wechat_chatroom_helper.wechat.dialog.WhiteListDialogBuilder
import com.zdy.project.wechat_chatroom_helper.wechat.manager.DrawableMaker
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.HookTrace
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.RuntimeInfo
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.classparser.WXObject
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.adapter.MainAdapter
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.adapter.MainAdapterLongClick
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.main.MainLauncherUI
import com.zdy.project.wechat_chatroom_helper.wechat.plugins.hook.message.MessageFactory
import de.robv.android.xposed.XposedHelpers
import network.ApiManager


/**
 * Created by Mr.Zdy on 2017/8/27.
 */

class ChatRoomView(private val mContext: Context, mContainer: ViewGroup) : ChatRoomContract.View {

    /**
     * 旧版本微信里是官方会话长按监听器，新版微信的列表已经不走旧 Adapter，
     * 这个对象可能拿不到，拿不到时就不响应长按，不能影响整个界面初始化。
     */
    private var mLongClickListener: Any? = null

    private lateinit var mPresenter: ChatRoomContract.Presenter
    private lateinit var swipeBackLayout: MySwipeBackLayout

    private val mainView: LinearLayout
    private val mRecyclerView: RecyclerView
    private lateinit var mToolbarContainer: ViewGroup
    private lateinit var mToolbar: Toolbar

    private lateinit var mAdapter: ChatRoomRecyclerViewAdapter

    private val notifyHandler = NotifyHandler(mContext.mainLooper)
    private var refreshFlag = 0L

    private var uuid = "0"

    override val isShowing: Boolean get() = !swipeBackLayout.isOpen

    init {
        val params = ViewGroup.MarginLayoutParams(
                ViewGroup.MarginLayoutParams.MATCH_PARENT, ViewGroup.MarginLayoutParams.MATCH_PARENT)

        mainView = LinearLayout(mContext)
        mainView.layoutParams = ViewGroup.LayoutParams(ScreenUtils.getScreenWidth(mContext),
                ViewGroup.LayoutParams.MATCH_PARENT)
        mainView.orientation = LinearLayout.VERTICAL


        mRecyclerView = object : RecyclerView(mContext) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {

                val rawX = event.rawX
                val rawY = event.rawY
                val coordinate = intArrayOf(rawX.toInt(), rawY.toInt())
                try {
                    mLongClickListener?.let {
                        XposedHelpers.setObjectField(it, MainAdapterLongClick.CoordinateField.name, coordinate)
                    }
                } catch (t: Throwable) {
                    // 长按菜单不可用时忽略
                }

                return super.dispatchTouchEvent(event)
            }
        }
        mRecyclerView.id = android.R.id.list
        mRecyclerView.layoutManager = LinearLayoutManager(mContext)
        mRecyclerView.layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        mRecyclerView.setBackgroundColor(Color.parseColor("#" + AppSaveInfo.helperColorInfo(mContext)))


        mainView.addView(initToolbar())
        mainView.addView(mRecyclerView)
        mainView.isClickable = true
        mainView.setPadding(0, ScreenUtils.getStatusHeight(mContext), 0, 0)

        initSwipeBack()

        mContainer.addView(swipeBackLayout, params)

        try {
            uuid = Settings.Secure.getString(mainView.context.contentResolver, Settings.Secure.ANDROID_ID)
            ApiManager.sendRequestForUserStatistics("init", uuid, Build.MODEL)
        } catch (e: Throwable) {
            e.printStackTrace()
        }

    }


    private fun initSwipeBack() {
        swipeBackLayout = MySwipeBackLayout(mContext)
        swipeBackLayout.attachToView(mainView, mContext)
        swipeBackLayout.setPanelSlideListener(object : BGASwipeBackLayout2.PanelSlideListener {
            override fun onPanelSlide(panel: View, slideOffset: Float) {
            }

            override fun onPanelOpened(panel: View) {
                RuntimeInfo.currentPage = PageType.MAIN
            }

            override fun onPanelClosed(panel: View) {

            }
        })
    }


    override fun setOnItemActionListener(listener: ChatRoomRecyclerViewAdapter.OnItemActionListener) {
        mAdapter.setOnItemActionListener(listener)
    }


    override fun show() {
        LogUtils.log("TrackHelperCan'tOpen, ChatRoomView -> show no params")
        show(ScreenUtils.getScreenWidth(mContext))
    }

    override fun dismiss() {
        dismiss(0)
    }

    override fun show(offest: Int) {
        LogUtils.log("TrackHelperCan'tOpen, ChatRoomView -> show, offest = ${offest}, swipeBackLayout = ${swipeBackLayout}")

        tryShow(offest, 0)
    }

    /**
     * 等 swipeBackLayout 完成 measure（mSlideableView 会被赋值）后再滑出。
     * 之前 mSlideableView 为 null 时是直接调 MainLauncherUI.restartMainActivity()，
     * 表现出来就是点一下「闪退回主页」；这里改成等重新布局 + 重试，不再重启 Activity。
     */
    private fun tryShow(offest: Int, attempt: Int) {
        if (swipeBackLayout.mSlideableView == null) {
            val pv = swipeBackLayout.parent as? View
            if (attempt == 0 || attempt == 25) {
                HookTrace.log("ChatRoomView show: mSlideableView null attempt=$attempt " +
                        "swipe=${swipeBackLayout.width}x${swipeBackLayout.height} vis=${swipeBackLayout.visibility} " +
                        "pv=${pv?.width}x${pv?.height} pvClass=${pv?.javaClass?.name} " +
                        "pvParent=${pv?.parent?.javaClass?.name} pvVisibility=${pv?.visibility}")
            }
            if (attempt < 25) {
                swipeBackLayout.requestLayout()
                pv?.requestLayout()
                mainView.postDelayed({ tryShow(offest, attempt + 1) }, 120)
                return
            }
            HookTrace.log("ChatRoomView show: give up, mSlideableView still null")
            return
        }
        if (attempt > 0) {
            HookTrace.log("ChatRoomView show: mSlideableView ready after attempt=$attempt " +
                    "swipe=${swipeBackLayout.width}x${swipeBackLayout.height}")
        }

        mRecyclerView
                .viewTreeObserver
                .addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
                    override fun onGlobalLayout() {
                        mRecyclerView.viewTreeObserver.removeOnGlobalLayoutListener(this)
                        if (swipeBackLayout.mSlideableView == null) {
                            HookTrace.log("ChatRoomView onGlobalLayout: mSlideableView null")
                        } else {
                            swipeBackLayout.closePane()
                        }
                    }
                })

        // 打开群聊助手时强制拿一次最新快照，避免复用主界面刚用过的缓存
        MessageFactory.invalidateChatRoomCache()
        refreshInner()
    }

    override fun dismiss(offest: Int) {
        swipeBackLayout.openPane()
    }

    override fun getCurrentData(): ArrayList<ChatInfoModel> {
        return mAdapter.data
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun init() {
        mAdapter = ChatRoomRecyclerViewAdapter(mContext)
        LogUtils.log("mRecyclerView = $mRecyclerView, mAdapter = $mAdapter")
        mRecyclerView.adapter = mAdapter

        mLongClickListener = try {
            MainAdapterLongClick.getConversationLongClickClassConstructor()
                    .newInstance(MainAdapter.originAdapter, MainAdapter.listView, MainLauncherUI.launcherUI, intArrayOf(300, 300))
        } catch (t: Throwable) {
            LogUtils.log("ChatRoomView init, longClickListener unavailable: $t")
            null
        }
        setOnItemActionListener(object : ChatRoomRecyclerViewAdapter.OnItemActionListener {
            override fun onItemClick(view: View, relativePosition: Int, chatInfoModel: ChatInfoModel) {

                /**
                 * 通过位运算确定当前回话是企业号
                 */
                if (chatInfoModel.field_attrflag.and(0x200000) == 0x200000) {
                    val intent = Intent(mContext, RuntimeInfo.classloader.loadClass("com.tencent.mm.ui.conversation.EnterpriseConversationUI"))
                    intent.putExtra("enterprise_biz_name", chatInfoModel.field_username)
                    intent.putExtra("enterprise_biz_display_name", chatInfoModel.nickname)
                    intent.putExtra("enterprise_from_scene", 1)
                    mContext.startActivity(intent)
                } else {
                    try {
                        val launcher = MainLauncherUI.launcherUI
                        XposedHelpers.callMethod(launcher, WXObject.MainUI.M.StartChattingOfLauncherUI, chatInfoModel.field_username, null, true)
                    } catch (t: Throwable) {
                        LogUtils.log("ChatRoomView onItemClick error: $t")
                    }
                }
            }

            override fun onItemLongClick(view: View, relativePosition: Int, chatInfoModel: ChatInfoModel): Boolean {
                val longClickListener = mLongClickListener ?: return false
                try {
                    MainAdapterLongClick.onItemLongClickMethodInvokeGetItemFlagNickName = chatInfoModel.field_username.toString()
                    XposedHelpers.callMethod(longClickListener, "onItemLongClick",
                            arrayOf(AdapterView::class.java, View::class.java, Int::class.java, Long::class.java),
                            MainAdapter.listView, view, 100000 + relativePosition + MainAdapter.listView.headerViewsCount, 0)
                } catch (t: Throwable) {
                    LogUtils.log("ChatRoomView onItemLongClick error: $t")
                    return false
                }
                return true
            }
        })


    }


    override fun refreshList(isForce: Boolean, data: Any?) {
        //强制刷新 直接刷新
        if (isForce) {
            refreshInner(true)
            return
        }

        //在主页的时候不刷
        if (RuntimeInfo.currentPage == PageType.MAIN) return

        if (LogUtils.isOpen()) {
            LogUtils.log("MessageHook 2021-09-18, refresh, RuntimeInfo.currentPage = ${RuntimeInfo.currentPage}")
        }

        val currentTimeMillis = System.currentTimeMillis()

        //上次刷新距离现在的时间间隔
        val interval = currentTimeMillis - refreshFlag

        if (LogUtils.isOpen()) {
            LogUtils.log("MessageHook 2021-09-18, refresh, currentTimeMillis = $currentTimeMillis, refreshFlag = $refreshFlag, interval = $interval")
        }

        //刷新小于三秒，安排三秒后刷新
        if (interval < 3000) {
            notifyHandler.removeCallbacksAndMessages(null)//先清空之前的安排消息
            notifyHandler.sendEmptyMessageDelayed(1, 3000 - interval)
        } else {
            refreshInner()
        }

    }

    private fun refreshInner(forceRefresh: Boolean = false) {
        if (LogUtils.isOpen()) {
            LogUtils.log("MessageHook 2021-09-18, refreshInner")
        }
        mainView.post {
            val newData = MessageFactory.getSpecChatRoom(forceRefresh)

            mAdapter.data = newData
            mAdapter.notifyDataSetChanged()
            refreshFlag = System.currentTimeMillis()
        }
    }

    inner class NotifyHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            refreshList(false, null)
        }
    }

    private fun initToolbar(): View {
        mToolbarContainer = RelativeLayout(mContext)

        mToolbar = Toolbar(mContext)

        val height = ScreenUtils.dip2px(mContext, 48f)
        val tintColor = Color.parseColor("#" + AppSaveInfo.nicknameColorInfo(mContext))

        mToolbar.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
        mToolbar.navigationIcon = BitmapDrawable(mContext.resources, DrawableMaker.getArrowBitMapForBack(tintColor))

        mToolbar.setNavigationOnClickListener { mPresenter.dismiss() }
        mToolbar.setBackgroundColor(Color.parseColor("#" + AppSaveInfo.toolbarColorInfo(mContext)))

        mToolbar.addView(TextView(mContext).apply {
            gravity = Gravity.CENTER
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(0, 0, ScreenUtils.dip2px(mContext, 72f), 0)
            }
            setTextColor(Color.parseColor("#" + AppSaveInfo.nicknameColorInfo(mContext)))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            text = "群助手"
        })

        val clazz: Class<*>
        try {
            clazz = Class.forName("android.widget.Toolbar")
//            val mTitleTextView = clazz.getDeclaredField("mTitleTextView")
//            mTitleTextView.isAccessible = true
//            val textView = mTitleTextView.get(mToolbar) as TextView
//            textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
//            textView.setTextColor(tintColor)

            val mNavButtonView = clazz.getDeclaredField("mNavButtonView")
            mNavButtonView.isAccessible = true
            val imageButton = mNavButtonView.get(mToolbar) as ImageButton
            val layoutParams = imageButton.layoutParams
            layoutParams.height = height
            layoutParams.width = ScreenUtils.dip2px(mContext, 56f)
            imageButton.layoutParams = layoutParams
            imageButton.scaleType = ImageView.ScaleType.FIT_CENTER

        } catch (e: ClassNotFoundException) {
            e.printStackTrace()
        } catch (e: IllegalAccessException) {
            e.printStackTrace()
        } catch (e: NoSuchFieldException) {
            e.printStackTrace()
        }

        val imageView = ImageView(mContext)

        val params = RelativeLayout.LayoutParams(height, height)
        params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)

        imageView.layoutParams = params
        val padding = height / 8
        imageView.setPadding(padding, padding, padding, padding)
        imageView.setImageDrawable(DrawableMaker.handleAvatarDrawable(mContext, 0x00000000, tintColor))

        imageView.setOnClickListener {
            val dialog = WhiteListDialogBuilder().getWhiteListDialog(mContext)
            dialog.show()
            dialog.setOnDismissListener {
                RuntimeInfo.chatRoomViewPresenter?.refreshList(false, Any())
                MainLauncherUI.refreshListMainUI()
            }
        }

        mToolbarContainer.addView(mToolbar)
        mToolbarContainer.addView(imageView)

        return mToolbarContainer
    }

    override fun setPresenter(presenter: ChatRoomContract.Presenter) {
        mPresenter = presenter
    }
}
