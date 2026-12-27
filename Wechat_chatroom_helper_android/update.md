人老了 要写更新 不然做了什么事情自己不知道，我知道这是md，累了不想用MD写了。


versionCode 56
versionName "1.4.21"

以微信8027版本为反编译的源包适配。https://dldir1.qq.com/weixin/android/weixin8027android2220_arm64_1.apk

同时在2022年六月更新了添加助手View页面至 微信MainActivity的方法
参见提交 #8961852664f15812f724bbb01dcaa8ee1a9bcdcb
现在大概不会一直循环打印日志了

主要整理了微信聊天列表 conversationItem获取时间 内容 群聊名称/服务号名称 的方法。

获取ConversationItem content的方法
private java.lang.CharSequence a(com.tencent.mm.storage.be beVar, com.tencent.mm.ui.conversation.k.d dVar, int i2, com.tencent.mm.ui.conversation.k.e eVar, boolean z, com.tencent.mm.protocal.protobuf.has has) {

获取ConversationItem 回话名称的方法
现在直接取bean字段的成员变量 可能某些情况有Bug，比如解散的群聊不显示名字 就显示群聊。

更新公告可以这么写：

1. 以8027为基准适配。
2. 优化初始化View时的性能。
3. 新增Bug 部分群聊/服务号名称 显示不正常。


versionCode 70
versionName "2.0.0"
日期：2026-12-26

基于微信 8.0.81（3240）适配的群助手大升级：

1. 群助手入口改为虚拟会话插入微信主会话列表，点击后打开微信官方 ConvBoxServiceConversationUI 二级页面，带官方返回按钮，不再是覆盖在主界面上的消息盒子。
2. 主列表隐藏 @chatroom 群聊（白名单除外），统一归拢到群助手；群助手入口使用模块自带的蓝色群助手图标，二级页面使用微信原生群聊图标，条目显示群聊名称和最新消息预览。
3. 修复小程序消息在列表里显示原始 XML 的问题，改为显示小程序名称。
4. 主页群助手入口预览改成仿服务号样式，只显示最新一条群消息预览（群名 + 消息内容）。
5. 群助手角标只统计未开启消息免打扰的群聊未读数：改用微信官方会话未读展示类型 com.tencent.mm.ui.conversation.c4.b(conv) 判断，只有 displayType == 2（普通未读数字）才计入角标，displayType == 1（红点）和 0 不计入；修复免打扰群聊来消息仍被统计的问题。
6. 二级页面支持实时刷新：来新消息时刷新消息预览，退出二级页面时触发主列表刷新；修复退出二级页面后主界面不刷新和二级页面不刷新的问题。
7. 冷启动首帧预加载群助手入口，减少完全停止微信后重新打开需要等数据加载才显示入口的问题。
8. 二级页面点击条目去掉水波纹/渐变动画，改成微信默认的无动画直接变灰（#EDEDED）；置顶条目使用置顶灰色背景，按压时显示更深灰色。
9. 二级页面长按恢复微信官方菜单：标为已读/标为未读、不显示该聊天、删除该聊天，并补上官方 ConvBox 菜单缺失的「置顶聊天 / 取消置顶」。
10. 去除模块自带的“有群聊置顶时群助手入口自动置顶”逻辑；群助手入口默认不跟随群聊置顶。
11. 主页长按群助手入口只显示「不显示该聊天」和「删除该聊天」，去掉前两项菜单；选择后隐藏群助手入口，有新群聊消息时自动恢复显示。
12. 移除模块自带的 Google 使用人数统计模块。
13. 精简模块 App：只保留群消息助手状态页，删除其他页面和入口。
14. 版本号升级为 2.0.0，versionCode 改为 70，并同时提供 release 与 debug 两个构建版本。
15. 日志增强：虚拟会话注入、未读群统计、免打扰判断（unreadGroup / displayType / officialS / apiMuted）等关键流程可通过 hook.log 定位问题。

2026-12-27 追加：支持国内版 / Google Play 版双版本共存（仍为 2.0.0 / versionCode 70）

16. 配置生成阶段读取微信 APK 的渠道号 cid：优先读取 BuildConfig.CHANNEL_ID_OVERRIDE（非 -1 时），否则解析 assets/channel.ini 的 CHANNEL 值；0 识别为国内版，1 识别为 Play 版，并把 cid 与 is_play_version 写入 config.json 顶层，配置向导同时打印识别结果。
17. 生成配置时按 cid 分流：国内版继续使用原 WXClassParser 扫描逻辑；Play 版写入 iq5/oq5/lh5 对应的 Play 类名配置，避免再把空字符串或国内版 zt5 类名写入 Play 配置。
18. 运行时采用“单 APK + 运行时变体识别 + 双 Hook 策略”：PluginEntry 先读 config.json 的 cid，再用 classLoader 关键类探测做一致性校验；cid 为 0 执行国内版原有 Hook，cid 为 1 执行 Play 版独立 Hook，配置缺失或切换版本后配置过期时以关键类探测兜底。
19. Play 版主列表适配：Hook iq5.e.g(iq5.n0) 摘除 @chatroom/@im.chatroom 群聊并插入虚拟「群助手」入口；捕获 oq5.v（RecyclerView）和 iq5.a1（ListView）适配器，使用 U2(forceResetAllData) 刷新；虚拟入口使用模块蓝色图标，摘要显示最新一条群消息预览，角标只统计未开启消息免打扰的群聊未读数（c4.b 判断，displayType==2 才计入）。
20. Play 版点击/长按/刷新适配：点击 z2.b 的虚拟会话打开官方 ConvBox 二级页面；主列表长按虚拟入口只显示「不显示该聊天」「删除该聊天」，隐藏入口后收到新群消息自动恢复；iq5.z.m / oq5.l.m 群聊变更事件被拦截并防抖触发主列表整表刷新与二级页刷新，避免单个群聊重新回到主列表。
21. Play 版二级页面适配：复用官方 ConvBoxServiceConversationUI/FmUI，识别 Play 的列表资源 t2t、空状态资源 eri；数据来自 Play 群聊快照；复用官方 p0/r0 菜单并补充 id=5「置顶聊天/取消置顶」，置顶状态读取 m4.K/l4.h2，置顶调用 m4.S，取消置顶调用 m4.V；退出二级页时触发主列表刷新。
22. 新增类：WechatVariant.kt（WechatVariant/WechatVariantDetector/WechatCidReader）、PlayClassConfig.kt、hook/play/PlayVirtualConversationHook.kt、hook/play/PlayChatRoomActivityHook.kt；国内版原有 Hook 逻辑保持不变。
23. 已重新编译并交付 release 与 debug 两个 APK。

2026-12-27 追加：第一阶段性能优化与版本号升级（2.1.2 / versionCode 72）

24. 日志分级：HookTrace 增加 isDebug、debug{}（懒加载字符串）、log（仅 debug 输出）和 error（release/debug 都输出）；debug 构建保留完整测试日志，release 构建只输出 Hook 失败、运行异常和崩溃日志，崩溃日志仍同步写入。
25. 热路径普通日志（主列表注入、群聊通知、单群刷新、整表刷新、二级页刷新、未读统计等）全部改为 debug{} 懒加载，release 构建下不拼接字符串、不调用 XposedBridge.log、不写文件。
26. 只保留微信主进程 com.tencent.mm 的 Hook：PluginEntry 在读取配置和注册 Hook 前判断 processName，`:appbrand0`、`:appbrand1`、`:tools`、`:push` 等子进程直接跳过；processName 为空时按主进程兜底。
27. 版本号改为 2.1.2，versionCode 改为 72，并重新编译交付 release/debug 两个 APK。
28. 修复群助手二级页面消息条目不按时间排序的问题：快照列表改为与微信官方会话列表一致，按原始 flag 降序、会话时间 conversationTime 降序排列（对应官方 SQL order by flag desc, conversationTime desc）；Play 版与国内版均在快照合并及单群更新后重新排序，随后重新编译 release/debug 两个 APK。

2026-12-27 追加：版本号升级为 2.1.3 / versionCode 73

29. 确认国内版同样存在二级页面快照按首次插入顺序展示的问题，官方国内版会话查询同样使用 order by flag desc, conversationTime desc；国内版 VirtualConversationHook 已与 Play 版一致改为原始 flag 降序、conversationTime 降序排序，并在快照合并与单群刷新后重新排序。
30. 版本号改为 2.1.3，versionCode 改为 73，并重新编译交付 release/debug 两个 APK。
