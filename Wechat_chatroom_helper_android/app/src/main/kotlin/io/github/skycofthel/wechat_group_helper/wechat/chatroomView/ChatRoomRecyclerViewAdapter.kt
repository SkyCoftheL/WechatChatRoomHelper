package io.github.skycofthel.wechat_group_helper.wechat.chatroomView

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import android.view.View
import android.view.ViewGroup
import io.github.skycofthel.wechat_group_helper.LogUtils
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.model.ChatInfoModel
import io.github.skycofthel.wechat_group_helper.wechat.chatroomView.swipe.GroupAssistantSwipeMenu
import io.github.skycofthel.wechat_group_helper.wechat.manager.DrawableMaker
import io.github.skycofthel.wechat_group_helper.wechat.plugins.RuntimeInfo
import io.github.skycofthel.wechat_group_helper.wechat.plugins.HookTrace
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Modifier
import java.util.*


@Suppress("DEPRECATION")
/**
 * Created by Mr.Zdy on 2017/8/27.
 */

class ChatRoomRecyclerViewAdapter constructor(
        private val mContext: Context,
        private val swipeMenu: GroupAssistantSwipeMenu? = null
) : RecyclerView.Adapter<ChatRoomViewHolder>() {


    private lateinit var onItemActionListener: OnItemActionListener

    var data = ArrayList<ChatInfoModel>()

    fun setOnItemActionListener(onDialogItemActionListener: OnItemActionListener) {
        this.onItemActionListener = onDialogItemActionListener
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        try {
            swipeMenu?.attachToRecyclerView(recyclerView)
        } catch (t: Throwable) {
            HookTrace.error("ChatRoomAdapter attach swipe failed: ${HookTrace.describeThrowable(t)}")
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChatRoomViewHolder {
        val contentView = ChatRoomViewFactory.getItemView(mContext)
        val containerView = try {
            swipeMenu?.wrapItemView(contentView) ?: contentView
        } catch (t: Throwable) {
            HookTrace.error("ChatRoomAdapter wrap swipe failed: ${HookTrace.describeThrowable(t)}")
            contentView
        }
        return ChatRoomViewHolder(containerView, contentView)
    }

    private fun getObject(position: Int): ChatInfoModel {
        return data[position]
    }

    override fun onBindViewHolder(holder: ChatRoomViewHolder, position: Int) {

        val item = getObject(position)

        if (LogUtils.isOpen()) {
            LogUtils.log("onBindViewHolder, position = $position, " + item.toString())
        }

//        val spannableStringBuilder = SpannableStringBuilder()
//        spannableStringBuilder.append("[${item.field_unReadCount}条]")
//        val firstLength = spannableStringBuilder.length
//        spannableStringBuilder.setSpan(ForegroundColorSpan(0xFFF44336.toInt()), 0, firstLength, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
//        spannableStringBuilder.append("[${item.field_unReadMuteCount}条]")
//        spannableStringBuilder.setSpan(ForegroundColorSpan(0xFFFFA726.toInt()), firstLength, spannableStringBuilder.length, SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE)
//        spannableStringBuilder.append(item.content)


        holder.nickname.text = item.nickname
        holder.content.text = item.content
        holder.time.text = item.conversationTime


        if (item.field_username.isNotEmpty()) {
            var avatarLoaded = false
            try {
                avatarLoaded = loadOfficialAvatar(holder.avatar, item.field_username.toString())
            } catch (_: Throwable) {
            }
            if (!avatarLoaded) {
                // 官方头像加载器不可用时才退回模块自带的蓝色头像
                holder.avatar.setImageDrawable(DrawableMaker.handleAvatarDrawable(mContext))
            }
            holder.contentView.setOnClickListener {
                onItemActionListener.onItemClick(holder.contentView, position, item)
            }
            holder.contentView.setOnLongClickListener {
                onItemActionListener.onItemLongClick(holder.contentView, position, item)
            }
        }

        holder.nickname.setTextColor(Color.parseColor("#" + AppSaveInfo.nicknameColorInfo(mContext)))
        holder.content.setTextColor(Color.parseColor("#" + AppSaveInfo.contentColorInfo(mContext)))
        holder.time.setTextColor(Color.parseColor("#" + AppSaveInfo.timeColorInfo(mContext)))
        holder.divider.setBackgroundColor(Color.parseColor("#" + AppSaveInfo.dividerColorInfo(mContext)))

        /**
         * 是否为置顶
         */
        if (item.stickyFlag != 0L) {
            holder.contentView.background = ChatRoomViewFactory.getItemViewBackgroundSticky(mContext)
        } else {
            holder.contentView.background = ChatRoomViewFactory.getItemViewBackground(mContext)
        }

        //不是免打扰的群
        if (item.chatRoomMuteFlag) {

            holder.mute.visibility = View.GONE
            holder.unreadMark.background = BitmapDrawable(mContext.resources)

            if (item.unReadCount > 0) {
                holder.unreadCount.background = DrawableMaker.getRedCircleDrawable()
                if (item.unReadCount > 99) holder.unreadCount.text = "…"
                else holder.unreadCount.text = item.unReadCount.toString()
            } else {
                holder.unreadCount.background = BitmapDrawable(mContext.resources)
                holder.unreadCount.text = ""
            }


        } else {
            holder.mute.visibility = View.VISIBLE
            holder.unreadCount.background = BitmapDrawable(mContext.resources)
            holder.unreadCount.text = ""

            if (item.unReadCount > 0) holder.unreadMark.background = DrawableMaker.getRedCircleDrawable()
            else holder.unreadMark.background = BitmapDrawable(mContext.resources)

        }

        try {
            swipeMenu?.bind(holder.containerView, item, position) { model, markAsRead ->
                if (::onItemActionListener.isInitialized) {
                    onItemActionListener.onSwipeToggleRead(position, model, markAsRead)
                }
            }
        } catch (t: Throwable) {
            HookTrace.error("ChatRoomAdapter bind swipe failed: ${HookTrace.describeThrowable(t)}")
        }

    }


//    override fun onBindViewHolder(holder: ChatRoomViewHolder, position: Int, payloads: MutableList<Any>) {
//        if (payloads.isEmpty()) {
//            onBindViewHolder(holder, position)
//        } else {
//            val bundle = payloads[0] as Bundle
//            val content = bundle.getCharSequence("content")
//            val conversationTime = bundle.getCharSequence("conversationTime")
//            val unReadMuteCount = bundle.getInt("unReadMuteCount")
//            val unReadCount = bundle.getInt("unReadCount")
//
//            if (content != null) holder.content.text = content
//            if (conversationTime != null) holder.time.text = conversationTime
//            if (unReadCount > 0)
//                holder.unread.background = ShapeDrawable(object : Shape() {
//                    override fun draw(canvas: Canvas, paint: Paint) {
//                        val size = (canvas.width / 2).toFloat()
//
//                        paint.isAntiAlias = true
//                        paint.color = -0x10000
//                        paint.style = Paint.Style.FILL_AND_STROKE
//                        canvas.drawCircle(size, size, size, paint)
//                    }
//                })
//            else holder.unread.background = BitmapDrawable(mContext.resources)
//        }
//    }

    override fun getItemCount(): Int {
        return data.size
    }

    interface OnItemActionListener {
        fun onItemClick(view: View, relativePosition: Int, chatInfoModel: ChatInfoModel)

        fun onItemLongClick(view: View, relativePosition: Int, chatInfoModel: ChatInfoModel): Boolean

        /** 左滑达到官方阈值后触发：markAsRead=true 标为已读，false 标为未读 */
        fun onSwipeToggleRead(relativePosition: Int, chatInfoModel: ChatInfoModel, markAsRead: Boolean) {
        }
    }

    companion object {
        /**
         * 微信 8.0.81 官方的头像加载器：com.tencent.mm.pluginsdk.ui.u
         *   static void b(ImageView, String username, float, boolean)
         * 官方主界面列表展示群头像用的就是它（群聊会由它自己合成/加载官方群头像）。
         */
        private val officialAvatarLoader: java.lang.reflect.Method? by lazy {
            try {
                val cls = XposedHelpers.findClass("com.tencent.mm.pluginsdk.ui.u", RuntimeInfo.classloader)
                cls.declaredMethods.firstOrNull {
                    Modifier.isStatic(it.modifiers) &&
                            it.parameterTypes.size == 4 &&
                            it.parameterTypes[0].name == "android.widget.ImageView" &&
                            it.parameterTypes[1] == String::class.java &&
                            it.parameterTypes[2] == Float::class.javaPrimitiveType &&
                            it.parameterTypes[3] == Boolean::class.javaPrimitiveType
                }?.apply { isAccessible = true }
            } catch (t: Throwable) {
                try {
                    HookTrace.debug { "ChatRoomAdapter, resolve official avatar loader failed: ${HookTrace.describeThrowable(t)}" }
                } catch (_: Throwable) {
                }
                null
            }
        }

        private var avatarLoaderErrorLogged = false

        /** 用微信官方头像加载器给 ImageView 设置头像，成功返回 true */
        private fun loadOfficialAvatar(imageView: ImageView, username: String): Boolean {
            val method = officialAvatarLoader ?: return false
            return try {
                method.invoke(null, imageView, username, 0.1f, false)
                true
            } catch (t: Throwable) {
                if (!avatarLoaderErrorLogged) {
                    avatarLoaderErrorLogged = true
                    HookTrace.debug { "ChatRoomAdapter, official avatar load error: ${HookTrace.describeThrowable(t)}" }
                }
                false
            }
        }
    }

}
