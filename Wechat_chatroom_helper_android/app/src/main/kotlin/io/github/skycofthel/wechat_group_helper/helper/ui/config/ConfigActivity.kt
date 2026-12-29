package io.github.skycofthel.wechat_group_helper.helper.ui.config

import android.os.Bundle
import androidx.annotation.ColorRes
import androidx.annotation.IdRes
import androidx.annotation.LayoutRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AppCompatActivity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.android.setupwizardlib.SetupWizardLayout
import com.android.setupwizardlib.view.NavigationBar
import io.github.skycofthel.wechat_group_helper.Constants
import io.github.skycofthel.wechat_group_helper.R
import io.github.skycofthel.wechat_group_helper.io.AppSaveInfo
import io.github.skycofthel.wechat_group_helper.io.WechatJsonUtils
import io.github.skycofthel.wechat_group_helper.helper.manager.PermissionHelper
import io.github.skycofthel.wechat_group_helper.helper.ui.newConfig.PermissionResult

class ConfigActivity : AppCompatActivity() {

    enum class PageName {
        WELCOME,//欢迎页面
        WRITE_AND_READ_FILE,//读写权限页面
        WRITE_CONFIG//写配置页面
    }


    private var currentPage: PageName = PageName.WELCOME

    private lateinit var setupWizardLayout: SetupWizardLayout
    private lateinit var mContainerLayout: ViewGroup
    private lateinit var syncHandler: SyncHandler


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide)
        setupWizardLayout = findViewById(R.id.setup_wizard_layout)
        mContainerLayout = findViewById(R.id.fragment_container)

        setupPage()

        setupWizardLayout.navigationBar.setNavigationBarListener(object : NavigationBar.NavigationBarListener {
            override fun onNavigateBack() {
                //后退
                gotoPriorPage()
            }

            override fun onNavigateNext() {
                //前进
                gotoNextPage()
            }
        })
    }

    /**
     * 进入下一个页面
     */
    fun gotoNextPage() {
        when (currentPage) {
            PageName.WELCOME -> {
                currentPage = PageName.WRITE_AND_READ_FILE
            }
            PageName.WRITE_AND_READ_FILE -> {
                currentPage = PageName.WRITE_CONFIG
            }
            PageName.WRITE_CONFIG -> {
                finish()
                return
            }
        }
        setupPage()
    }


    /**
     * 进入上一个页面
     */
    fun gotoPriorPage() {
        when (currentPage) {
            PageName.WELCOME -> {
                finish()
                return
            }
            PageName.WRITE_AND_READ_FILE -> {
                currentPage = PageName.WELCOME
            }
            PageName.WRITE_CONFIG -> {
                currentPage = PageName.WRITE_AND_READ_FILE
            }
        }
        setupPage()
    }


    private fun setupPage() {
        when (currentPage) {
            PageName.WELCOME -> {
                setupWizardLayout.navigationBar.backButton.visibility = View.GONE
                initLayout(mContainerLayout, R.layout.config_layout_step_1, R.string.config_step1_title, true)
            }
            PageName.WRITE_AND_READ_FILE -> {
                setupWizardLayout.navigationBar.backButton.visibility = View.VISIBLE
                initLayout(mContainerLayout, R.layout.config_layout_step_2, R.string.config_step2_title, false)
                checkPermission()
            }
            PageName.WRITE_CONFIG -> {
                setupWizardLayout.navigationBar.backButton.visibility = View.VISIBLE
                initLayout(mContainerLayout, R.layout.config_layout_step_3, R.string.config_step3_title, false)
                parseApkClasses()
            }
        }
    }




    private fun initLayout(viewGroup: ViewGroup, @LayoutRes layout: Int, @StringRes title: Int, nextButtonEnable: Boolean) {
        viewGroup.removeAllViews()
        val inflate = LayoutInflater.from(this).inflate(layout, viewGroup, false)
        viewGroup.addView(inflate)
        setupWizardLayout.setHeaderText(title)
        setupWizardLayout.headerTextView.setTextColor(ContextCompat.getColor(this, R.color.white_100))
        setNavigationBarNextButtonEnabled(nextButtonEnable)
    }


    /**
     * 设置继续按钮是否可以点击
     */
    fun setNavigationBarNextButtonEnabled(nextButtonEnable: Boolean) {
        setupWizardLayout.navigationBar.nextButton.isEnabled = nextButtonEnable
    }

    private fun initColorTextView(@IdRes id: Int, @StringRes text: Int, @ColorRes color: Int) {
        val textView = findViewById<TextView>(id)
        textView.setText(text)
        textView.setTextColor(ContextCompat.getColor(this, color))
    }

    /**
     * 检查权限设置
     */
    private fun checkPermission() {
        applyPermissionState(PermissionHelper.check(this))

        findViewById<View>(R.id.config_step2_button1)?.setOnClickListener {
            when (PermissionHelper.check(this)) {
                PermissionResult.Pass -> {
                    applyPermissionState(PermissionResult.Pass)
                }
                // Android 10 及以下：弹系统运行时权限弹窗
                // Android 11+（含 Android 13）：跳转到系统的「所有文件访问权限」授权页
                PermissionResult.Ask -> {
                    PermissionHelper.requestPermission(this)
                }
                // 已经拒绝过 / 已去过授权页仍未开：再跳一次对应的系统授权页
                PermissionResult.Deny -> {
                    PermissionHelper.gotoPermissionPage(this)
                }
                PermissionResult.Wait -> {
                    applyPermissionState(PermissionResult.Wait)
                }
            }
        }
    }

    /**
     * 根据权限检查结果刷新权限设置页面
     */
    private fun applyPermissionState(result: PermissionResult) {
        when (result) {
            PermissionResult.Pass -> {
                initColorTextView(R.id.config_step2_text1, R.string.config_permission_success, R.color.right_color)
                WechatJsonUtils.init(this)
                setNavigationBarNextButtonEnabled(true)
            }
            PermissionResult.Ask -> {
                initColorTextView(R.id.config_step2_text1, R.string.config_step2_text1, R.color.warm_color)
                setNavigationBarNextButtonEnabled(false)
            }
            PermissionResult.Deny -> {
                initColorTextView(R.id.config_step2_text1, R.string.config_permission_fail, R.color.error_color)
                setNavigationBarNextButtonEnabled(false)
            }
            PermissionResult.Wait -> {
                initColorTextView(R.id.config_step2_text1, R.string.config_permission_wait, R.color.warm_color)
                setNavigationBarNextButtonEnabled(false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统授权页 / 权限弹窗返回时重新检查一遍权限
        if (currentPage == PageName.WRITE_AND_READ_FILE) {
            checkPermission()
        }
    }

    /**
     * 查找微信配置类
     */
    private fun parseApkClasses() {
        AppSaveInfo.setSuitWechatDataInfo(false)
        WechatJsonUtils.putFileString()

        val publicSourceDir = this.packageManager.getApplicationInfo(Constants.WECHAT_PACKAGE_NAME, 0).publicSourceDir
        val optimizedDirectory = getDir("dex", 0).absolutePath

        syncHandler = SyncHandler(this)
        task = ClassParseSyncTask(syncHandler, this)
        task?.execute(publicSourceDir, optimizedDirectory)
    }

    var task: ClassParseSyncTask? = null

    override fun onDestroy() {
        super.onDestroy()
        task?.cancel(true)
    }

}