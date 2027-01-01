package io.github.skycofthel.wechat_group_helper.wechat.chatroomView

import androidx.recyclerview.widget.RecyclerView
import android.view.View
import android.widget.ImageView
import android.widget.TextView

/**
 * Created by Mr.Zdy on 2017/8/27.
 */

class ChatRoomViewHolder(
        val containerView: View,
        val contentView: View = containerView
) : RecyclerView.ViewHolder(containerView) {

    var avatar: ImageView = contentView.findViewById(ChatRoomViewFactory.id_avatar)
    var nickname: TextView = contentView.findViewById(ChatRoomViewFactory.id_nickname)
    var time: TextView = contentView.findViewById(ChatRoomViewFactory.id_time)
    var msgState: ImageView = contentView.findViewById(ChatRoomViewFactory.id_msg_state)
    var content: TextView = contentView.findViewById(ChatRoomViewFactory.id_content)
    var unreadMark: View = contentView.findViewById(ChatRoomViewFactory.id_unread_mark)
    var unreadCount: TextView = contentView.findViewById(ChatRoomViewFactory.id_unread_count)
    var divider: View = contentView.findViewById(ChatRoomViewFactory.id_divider)
    var mute: ImageView = contentView.findViewById(ChatRoomViewFactory.id_mute)

}
