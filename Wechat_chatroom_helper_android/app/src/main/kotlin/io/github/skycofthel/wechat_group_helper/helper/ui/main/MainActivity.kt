package io.github.skycofthel.wechat_group_helper.helper.ui.main

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import io.github.skycofthel.wechat_group_helper.R
import io.github.skycofthel.wechat_group_helper.helper.ui.BaseActivity
import io.github.skycofthel.wechat_group_helper.helper.ui.config.ConfigActivity


class MainActivity : BaseActivity() {

    companion object {
        @JvmStatic
        val WRITE_EXTERNAL_STORAGE_RESULT_CODE = 124

        @JvmStatic
        val FILE_INIT_SUCCESS = "file_init_success"
    }

    private lateinit var listContent: LinearLayout


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        supportActionBar?.setTitle(R.string.app_name)

        //加載佈局
        setContentView(R.layout.activity_main)
        listContent = findViewById(R.id.list_content)
    }


    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) {
            initSetting()
        }
    }

    private fun initSetting() {
        listContent.removeAllViews()

        val label = "群消息助手状态"
        val itemView = LayoutInflater.from(thisActivity).inflate(R.layout.layout_setting_item, listContent, false)
        val text1 = itemView.findViewById<TextView>(android.R.id.text1)
        text1.text = label
        itemView.setOnClickListener {
            thisActivity.startActivity(Intent(thisActivity, ConfigActivity::class.java))
        }

        listContent.addView(itemView)
    }

}