package io.github.skycofthel.wechat_group_helper.helper.manager

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.blankj.utilcode.util.SPUtils
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.helper.ui.main.MainActivity
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.PermissionResult

/**
 * Created by Mr.Zdy on 2017/11/3.
 */
class PermissionHelper(private var context: Context) {

    companion object {

        @JvmStatic
        val ALLOW = 0

        @JvmStatic
        val DENY = 2

        @JvmStatic
        val ASK = 1

        @JvmStatic
        fun checkFile(activity: Activity): PermissionHelper {

            val permissionHelper = PermissionHelper(activity)

            //没有权限
            if (ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                //拒絕過權限授予，直接提醒跳轉到設置
                if (!ActivityCompat.shouldShowRequestPermissionRationale(
                        activity,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                    && SPUtils.getInstance().getBoolean("Permission_Flag", false)
                ) {
                }
                //請求權限授予
                else {
                }
            }
            //有权限，初始化文件
            else {
                WechatJsonUtils.init(activity)
            }
            return permissionHelper
        }

        private const val SP_KEY_PERMISSION_FLAG = "Permission_Flag"

        /** Android 11+ 已经拉起过一次「所有文件访问权限」系统授权页 */
        private const val SP_KEY_ALL_FILES_ACCESS_ASKED = "AllFilesAccessAsked"

        /**
         * 打开系统的「所有文件访问权限」授权页（Android 11+ 没有运行时权限弹窗，只能去系统页面开开关）。
         * @return 是否成功打开
         */
        @SuppressLint("NewApi")
        private fun gotoAllFilesAccessPage(activity: Activity): Boolean {
            val intents = listOf(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${activity.packageName}")
                ),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            )
            for (intent in intents) {
                try {
                    activity.startActivity(intent)
                    return true
                } catch (t: Throwable) {
                    // 当前系统没有这个页面，换下一个兜底
                }
            }
            return false
        }

        @JvmStatic
        fun requestPermission(activity: Activity) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Android 11+：WRITE_EXTERNAL_STORAGE 已经失效，申请也不会弹窗，
                // 必须让用户去系统里打开「所有文件访问权限」
                SPUtils.getInstance().put(SP_KEY_ALL_FILES_ACCESS_ASKED, true)
                if (!gotoAllFilesAccessPage(activity)) {
                    gotoPermissionPage(activity)
                }
            } else {
                SPUtils.getInstance().put(SP_KEY_PERMISSION_FLAG, true)
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    ),
                    MainActivity.WRITE_EXTERNAL_STORAGE_RESULT_CODE
                )
            }
        }

        @JvmStatic
        fun gotoPermissionPage(activity: Activity) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                SPUtils.getInstance().put(SP_KEY_ALL_FILES_ACCESS_ASKED, true)
                if (gotoAllFilesAccessPage(activity)) return
            }
            val intent = Intent().also { intent ->
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                intent.action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                intent.data = Uri.fromParts("package", activity.packageName, null)
            }
            activity.startActivity(intent)
        }


        @SuppressLint("NewApi")
        @JvmStatic
        fun check(activity: Activity): PermissionResult {
            // Android 11+（含 Android 13）：没有运行时弹窗，看是否已经拿到「所有文件访问权限」
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                return if (Environment.isExternalStorageManager()) {
                    PermissionResult.Pass
                } else if (SPUtils.getInstance().getBoolean(SP_KEY_ALL_FILES_ACCESS_ASKED, false)) {
                    // 已经带用户去系统授权页看过一次但仍未开启
                    PermissionResult.Deny
                } else {
                    PermissionResult.Ask
                }
            }
            val isHavePermission = ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
            return if (isHavePermission) {
                //拒絕過權限授予
                if (!ActivityCompat.shouldShowRequestPermissionRationale(
                        activity, Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                    && SPUtils.getInstance().getBoolean(SP_KEY_PERMISSION_FLAG, false)
                ) {
                    PermissionResult.Deny
                }
                //請求權限授予
                else {
                    PermissionResult.Ask
                }
            } else PermissionResult.Pass
        }
    }

}