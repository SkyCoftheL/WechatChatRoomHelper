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

2026-12-27 追加：修复“折叠该聊天”与群助手的冲突（2.1.4 / versionCode 74）

31. 国内版与 Play 版同步识别已折叠群聊：会话 parentRef 为 message_fold，或官方“折叠的聊天”展开事件（会话通知 type=8 的 username 名单）标记过的群聊，统一视为已折叠群聊。
32. 已折叠群聊不再进入群助手快照与未读/摘要统计，并从群助手二级页面隐藏；主列表数据源返回这类会话时原样保留，让微信官方“折叠的聊天”区域自己展示，点击走官方折叠/展开逻辑而不是进入群助手。
33. 修复快照只增不删的问题：注入主列表或收到单群变更时会清理已折叠群聊的快照；单群刷新 refreshSingleChatRoom 遇到已折叠群聊直接移除快照并刷新二级页，不再把折叠群重新塞回群助手。
34. 群聊折叠/展开的批量通知（type=8）不再被模块吞掉，记录官方传来的折叠名单并触发整表刷新；折叠状态下仍能出现在主列表的群聊会从折叠名单移除，重新归入群助手。所有群聊都折叠时仍保留群助手空入口，不抢占官方折叠区域。
35. 版本号改为 2.1.4，versionCode 改为 74，并重新编译交付 release/debug 两个 APK。

2026-12-27 追加：修复 2.1.4 折叠群聊识别在展开态失效的问题（2.1.5 / versionCode 75）

36. 根据 Play 版 debug 日志（folded=0、fold batch notify names=1 groups=0）与 targe_play 源码确认：官方「折叠的聊天」在展开态（fold_button_status_int_sync=262144）会通过 ij5.x.i(list, "") 清空被折叠会话的 parentRef，但会话仍保留置顶 flag（0x4000000000000000）；官方 m4.H()/I()/K()、oq5.i1.C() 与 performAllCollapse() 都是按「置顶 flag + foldStatus != 65536」判定折叠区成员，所以 2.1.4 只检查 parentRef 与 type=8 名单时折叠群会被重新收进群助手。
37. 国内版与 Play 版的 isFoldedGroup 统一改为：parentRef == "message_fold"；或 foldStatus != 65536 且会话仍处于置顶态（0x4000000000000000）；或处于官方 type=8 折叠名单内。展开态显示在主列表的折叠群原样保留给官方折叠区域，不再进入群助手快照与二级页面。
38. 取消置顶 / 取消折叠时清理缓存名单：注入主列表和 refreshSingleChatRoom 中，若 parentRef 不是 message_fold 且会话已不再置顶（或折叠功能已关闭），从 foldedGroupUsernames 移除该群；折叠群刷新仍会从快照删除并刷新二级页，结束群聊“消失后回不来”的状态。
39. 日志补充 foldStatus、pinned 及 type=8 名单样例，便于后续直接确认官方折叠状态与名单内容。
40. 版本号改为 2.1.5，versionCode 改为 75，并重新编译交付 release/debug 两个 APK。

2026-12-27 追加：补齐折叠开关诊断日志（2.1.6 / versionCode 76，debug 版）

41. 根据 targe_play/mm/ui/SingleChatInfoUI.java 确认：聊天设置页“消息免打扰 -> 折叠该聊天”开关 key 为 room_set_to_conv_box，点击后仅通过 lq3.e(CHAT_DETAIL, REQUEST, FOLD_CHAT/UNFOLD_CHAT) 发送服务端请求，本地写入发生在其后的服务端回调/会话存储更新中。
42. Play 版 debug 构建补充折叠诊断 Hook：聊天设置页 onPreferenceTreeClick、ln.j2.M1(parentRef setter)、ij5.x.g/h/i（parentRef/attrflag 批量写入）、m4.k(message_fold 删除)、m4.h/i（会话更新落库）均输出目标会话 parentRef、置顶 flag、attrflag 及 bit2、foldStatus 原始值与反射异常、foldDb 名单；inject 汇总日志不再仅限前 4 次，并输出目标会话是否出现在 rawList；refreshSingleChatRoom 每次输出完整状态。
43. 版本号改为 2.1.6，versionCode 改为 76，本次仅编译交付 debug APK 用于验证折叠开关写入链路。

2026-12-27 追加：修复“折叠该聊天”写入 conversationboxservice 的识别问题（2.1.7 / versionCode 77，debug 版）

44. 根据 Play 版 wcrh_hook(10).log 与国内版 wcrh_hook(11).log 确认：“折叠该聊天”开启后官方实际将会话 parentRef 写为 conversationboxservice（不是 message_fold），且 fold_button_status_int_sync 保持 65536 不变；此前 isFoldedGroup() 只认 message_fold 与折叠区置顶态，导致 Play 版群助手二级页仍保留该群、继续刷新快照，国内版则只是碰巧被 MessageFactory SQL 过滤隐藏。
45. 国内版与 Play 版 VirtualConversationHook / PlayVirtualConversationHook 统一增加 CONV_BOX_PARENT_REF = "conversationboxservice"：isFoldedGroup()、inject 主列表注入、refreshSingleChatRoom 单群刷新都识别 conversationboxservice 为已折叠；收到折叠会话变更时直接移除群助手快照并刷新二级页，不再更新未读/摘要。
46. 国内版 MessageFactory.SqlForGetAllChatRoom 改为只查询 parentRef 为 null 或空字符串的群聊，明确排除 message_fold 与 conversationboxservice，不再依赖 SQL 条件“碰巧”隐藏已折叠群。
47. 修复点击官方“折叠的聊天”入口可能被群助手二次页面 Hook 劫持的问题：ChatRoomActivityHook / PlayChatRoomActivityHook 启动群助手二级页时写入自定义 extra wechat_chatroom_helper_group_assistant_page=true；ConvBoxServiceConversationUI 的注入逻辑只在存在该 extra 时生效，官方自己打开的折叠聊天入口保持官方标题、官方列表与官方点击逻辑。
48. Play 版诊断日志补充 conversationboxservice 相关 m4 更新与删除日志；版本号改为 2.1.7，versionCode 改为 77，本次交付 debug APK 继续测试国内版与 Play 版折叠效果。

2026-12-27 追加：发布“折叠该聊天”修复正式版（2.1.8 / versionCode 78）

49. 根据 Play 版 wcrh_hook(12).log 与国内版 wcrh_hook(13).log 验证：折叠群聊已能被正确识别为 parentRef=conversationboxservice，折叠后从群助手二级页面移除并跳过群助手快照/未读更新；取消折叠后重新回到群助手。
50. 验证点击官方“折叠的聊天”入口时模块不再注入群助手页面，保持微信官方折叠聊天列表与交互；Play 版与国内版均通过。
51. 版本号改为 2.1.8，versionCode 改为 78，并同时编译交付 release 与 debug 两个 APK。

2026-12-28 追加：会话通知去重优化（2.1.9 / versionCode 79）

52. 国内版与 Play 版统一增加群聊变更通知合并：type=2/3/4 通知按 username 进入 100ms 合并窗口，同一群窗口内连续多次通知只刷新一次；窗口结束时重新通过官方 h(username) 读取最新会话状态，避免丢失最新未读或摘要。
53. 仍保持即时拦截官方增量回调（param.result = null），不让群聊被官方塞回主列表；type=8 折叠通知继续走原有 handleFoldBatchNotify 逻辑；type=5 删除通知立即执行并移除该群尚未执行的合并任务。
54. 增加第二层内容去重：刷新单群后比较展示与排序相关字段（群名、摘要、会话时间、未读数、flag、置顶状态、免打扰状态）；内容完全一致时直接跳过快照更新、全量排序、缓存失效与主列表/二级页刷新。保留“不显示该聊天”后新消息恢复入口逻辑。
55. Play 版折叠诊断 foldDb 只在 debug 构建读取，避免 release 热路径反复反射读取不存在的 ij5.y 字段；版本号改为 2.1.9，versionCode 改为 79，并同时编译交付 release 与 debug 两个 APK。

2026-12-28 追加：按国内版 / Play 版真实链路分别优化（2.1.10 / versionCode 80）

56. 国内版通知优化聚焦实际热路径 eu5.m.m + MessageFactory：仅 eu5.m.m 的 type=2/3/4 使用 100ms 按群合并队列；旧版 ListView 兼容入口 zt5.z.m 独立走立即刷新，不再共用新版批处理状态。
57. 国内版通知批次只在检测到至少一个群发生变化时调用一次 MessageFactory.invalidateChatRoomCache()，随后统一触发主列表刷新和二级页刷新；ChatRoomActivityHook.refreshIfActive() 改为 getSpecChatRoom(false)，缓存失效后查一次 DB，800ms 内的重复 UI 刷新复用结果，避免 forceRefresh=true 反复全表查询 rconversation + rcontact；折叠/展开批量通知也同步失效缓存。
58. Play 版折叠诊断 Hook（SingleChatInfoUI、parentRef.setter、ij5.x、m4.k/h/i）仅在 debug 构建安装，release 不再因每次 m4.h/i 写入执行诊断反射和折叠状态读取。
59. Play 版围绕 m4.h/i 重复写入与内存快照优化：缓存每个群最近一次应用的完整展示状态（官方 a0 名称/摘要/时间 + parentRef/foldStatus/flag/attr/未读数/免打扰状态），后续通知读到完全一致状态时直接跳过快照重建与刷新；已折叠且不在群助手快照中的群重复通知直接短路，不再触发主列表/二级页刷新。
60. 版本号改为 2.1.10，versionCode 改为 80，并同时编译交付 release 与 debug 两个 APK。

2026-12-29 追加：包名与源码路径全量迁移

61. 将模块 applicationId / namespace 从 com.zdy.project.wechat_chatroom_helper 改为 io.github.skycofthel.wechat_group_helper；java/kotlin 源码目录、所有 package/import/全限定引用、AndroidManifest 组件名与 assets/xposed_init 入口同步迁移；debug 安装包随之为 io.github.skycofthel.wechat_group_helper.debug。
62. 内部自定义 extra 键名从 wechat_chatroom_helper_group_assistant_page 改为 wechat_group_helper_group_assistant_page；xposedscope 仍为 com.tencent.mm，外部配置目录 /Documents/WechatChatroomHelper 保持不变。版本号维持 2.1.10 / versionCode 80，同时编译 release 与 debug 两个 APK。
63. 修复 LSPosed 作用域页不显示推荐应用的问题：在 AndroidManifest.xml 的 application 下补充 meta-data xposedscope 指向 @array/xposedscope。LSPosed 不会自动扫描 res/values/arrays.xml，必须通过该 meta-data 声明；arrays.xml 资源本身在释放包和调试包中均已包含 com.tencent.mm。

64. 全量重构扫描修复：MyApplication 从遗留包 ui 迁移到 io.github.skycofthel.wechat_group_helper.helper（同步 5 处 import 与 Manifest），FunctionSettingActivity 的桌面别名组件名改用 Constants.LAUNCHER_ALIAS，修复 debug 包 applicationIdSuffix 导致 ComponentName 指向不存在组件的问题。

2026-12-30 追加：修复置顶群进入聊天后被误判为已折叠、从群助手移出并回到首页的问题（维持 2.1.10 / versionCode 80）

65. 根据 Play 版 debug 日志确认：foldStatus=65536（官方折叠区未启用）时，官方 storage.m4.i(conv,false) 会在置顶群未读清零后把 parentRef 写为 message_fold；该字段只是官方对“置顶且无未读”会话的存储维护，并不代表群聊属于“折叠的聊天”。原 isFoldedGroup() 先判断 parentRef=message_fold 就返回 true，导致 refreshSingleChatRoom 把群聊从群助手快照删除、inject 又将其保留在首页。
66. Play 版 PlayVirtualConversationHook 按官方逻辑修正折叠判定：conversationboxservice（“消息免打扰 -> 折叠该聊天”）始终视为已折叠；message_fold 仅在官方折叠区启用（foldStatus != 65536）且会话处于置顶态时视为折叠，foldStatus=65536 时忽略 message_fold，置顶群继续收入群助手。同步修正 inject / refreshSingleChatRoom 的 foldedGroupUsernames 缓存更新，只在真正判定为折叠时加入。
67. 国内版 VirtualConversationHook 同步按官方 n4.O() / n4.K() 逻辑修正 isFoldedGroup 与折叠缓存；MessageFactory.SqlForGetAllChatRoom 改为动态条件：foldStatus=65536 时二级页 SQL 允许 parentRef='message_fold' 的群聊参与查询，官方折叠区启用时维持只查 parentRef 为空，conversationboxservice 始终排除。
68. 修复国内版与 Play 版 type=8 折叠批量通知把 payload 中所有群聊无条件标为折叠的问题：type=8 名单既可能来自折叠也可能来自展开/清空，现改为逐个回查官方会话存储（Play: m4.p，国内: n4.q），按当前 foldStatus、置顶态和 parentRef 重新判定后再移除快照或刷新，不再盲目清空/覆盖折叠名单。
69. 版本号维持 2.1.10 / versionCode 80，已重新编译 release 与 debug 两个 APK。
70. 根据国内版 wcrh_hook(14).log 复核：置顶操作后进入群聊时官方 n4.j(conv,false) 同样把 parentRef 写成 message_fold（foldStatus=65536），旧版立即在 refreshSingleChatRoom 判定 folded=true 并在下一次 inject 变为 folded=1/removed=0。国内版修复已按上述逻辑覆盖该链路，并补充 foldReason、ignoredMessageFold 及 type=8 单群回查状态日志，便于用新 debug 包确认置顶群保持收纳在群助手中；本次未修改 Play 版代码。

2026-12-30 追加：发布 2.1.11 / versionCode 81，release 与 debug 使用相同包名

71. 版本号改为 2.1.11，versionCode 改为 81。
72. 移除 debug 构建的 applicationIdSuffix ".debug"，release 与 debug 统一使用包名 io.github.skycofthel.wechat_group_helper，两者仍通过 BuildConfig.BUILD_TYPE 区分日志级别；未修复 MainAdapter / MainAdapterLongClick 旧版 Hook 失败问题。

2026-12-31 追加：修复群助手二级页进入群聊时的底部导航栏 inset 跳动（维持 2.1.11 / versionCode 81）

73. 国内版 ChatRoomActivityHook 增加 `hookCnChatInsetFix()`：只在模块标记的 `ConvBoxServiceConversationUI` 且 `BaseConversationUI.startChattingRunnable(c0).a()` 同步执行期间，把 `HomeUI.FitSystemWindowLayoutView.fitSystemWindows` 收到的 bottom=0 Rect 补成当前 `rootWindowInsets` 的真实系统栏 bottom；runnable 结束后再通过官方 `FitSystemWindowLayoutView.fitSystemWindows` 补一次完整系统栏 Rect，让 `ChattingUILayout` 在首帧绘制前完成底部 padding（保留国内版无 EdgeToEdgeWrapperLayout 的官方链路）。
74. Play 版 PlayChatRoomActivityHook 增加 `hookPlayChatLayoutInsetFix()`：不改动 Play 的 `EdgeToEdgeWrapperLayout` / 窗口标志，只在模块标记的 `ConvBoxServiceConversationUI` 进入聊天期间拦截 `ChattingUILayout.fitSystemWindows` 的 bottom=0 Rect 并补成真实导航栏 bottom；runnable 结束后按官方 fitsSystemWindows 开关方式对 `ChattingUILayout` 应用完整系统栏 Rect，避免首次 inset 晚到和再次进入被重置导致的抬高跳动。
75. 该修复仅作用于模块自己打开的群助手二级页聊天入口，不影响微信官方服务号/折叠聊天等官方 `ConvBoxServiceConversationUI`；版本号保持 2.1.11 / versionCode 81，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：配置获取页增加微信版本门槛校验

76. 配置获取流程（ConfigActivity / ClassParseSyncTask）在解析类之前先校验微信版本：国内版（cid=0）要求 versionCode >= 3240，Play 版（cid=1）要求 versionCode >= 3204；低于门槛时不扫描类、不写入配置项，并在页面上用红色错误日志提示当前版本与需要微信版本号 >= 对应门槛。
77. 校验通过后 `config.json` 的 `wechat_version` 字段改为直接写入从微信 APK 元数据读取到的 versionCode（如 `3240`），不再依赖可能返回 -1 的包列表查询；同时保留 `wechat_version_name` 等原字段。版本号保持 2.1.11 / versionCode 81，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：发布 2.1.13 / versionCode 83

78. 版本号改为 2.1.13，versionCode 改为 83，并重新编译交付 release 与 debug 两个 APK。

2026-12-31 追加：群助手二级页条目支持官方左滑快捷标记已读/未读（维持 2.1.13 / versionCode 83）

79. 国内版新增 `CnGroupAssistantSwipeMenu`：条目外层套国内版官方左滑容器 `oo5.p`，菜单数据用 `oo5.a/oo5.c/oo5.v` 构造，图标/文案复刻官方 `unreadmode.f0`（未读显示「标为已读」+`icons_outlined_unread`，已读显示「标为未读」+`check_mark_filled`，背景 `Indigo_100`，宽度 80dp、字号走官方 `yj5.a.f(Context, R.dimen.ja)`）；因官方 `oo5.p` 阈值回调内联了 `unreadmode.y` 强转，模块不设置该监听，改由 RecyclerView 的 `OnItemTouchListener` 按官方同一公式（`-contentView.translationX >= totalMenuWidth * 0.8`）检测阈值，滑回阈值内视为取消并恢复菜单状态；抬手后复用官方 `r0.onMMMenuItemSelected(id=1 标为未读 / id=2 标为已读)` 动作与既有刷新 Hook。
80. Play 版新增 `PlayGroupAssistantSwipeMenu`：使用 Play 版官方左滑容器 `yk5.p` 与菜单 `yk5.a/yk5.c/yk5.v`，字段按 Play DEX 结构 a=id/b=title/c=icon/d=background/e=-1/f=textSize/g=width 赋值（带按类型顺序兜底），资源走官方 `R.dimen.f3` / `R.dimen.vv` / `R.drawable.Indigo_100` / `R.string.tm1`、`tm2` / `R.raw.icons_outlined_unread`、`check_mark_filled`（通过官方 `com.tencent.mm.ui.ol.e` 加载着色），动作复用 Play 官方 `r0.onMMMenuItemSelected(id=1/2)`，刷新走既有 Play Hook。
81. Adapter/ViewHolder 改造：`ChatRoomViewHolder` 区分 `containerView`（外层左滑容器）与 `contentView`（模块原条目），点击/长按/背景与所有子 View 查找保持在 `contentView`，原有数据源、点击、长按、刷新逻辑不变；`ChatRoomRecyclerViewAdapter` 在绑定阶段同步菜单状态、复位滑动位移，并将左滑动作回调到各版本 Activity Hook；创建左滑 Helper 失败时自动回退为无左滑的原条目，不影响原有页面。
82. 版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：修复 Play 版群助手二级页左滑后无法标记已读/未读（仅改 Play 版）

83. 根据 Play 版 debug 日志 `wcrh_hook(18).log` 与导出源码 `yk5.p` 确认：`yk5.p` 在 `onInterceptTouchEvent(ACTION_MOVE)`、`onTouchEvent(ACTION_MOVE)` 和 `onTouchEvent(ACTION_DOWN)` 中都会调用父 View 的 `requestDisallowInterceptTouchEvent(true)`，导致原 `RecyclerView.OnItemTouchListener.onInterceptTouchEvent` 收不到后续 MOVE/UP，阈值检测永远不成立，`toggleConversationReadUnload` 从未进入。
84. Play 版 `PlayGroupAssistantSwipeMenu` 移除 `OnItemTouchListener` 监听方案：新增 `beforeChildDispatch(rv, ev)` / `afterChildDispatch(ev)`，由 `PlayChatRoomActivityHook` 已有的自定义 `RecyclerView.dispatchTouchEvent()` 在 `super.dispatchTouchEvent(ev)` 前后旁路调用；DOWN 记录 `findChildViewUnder` 命中的 `yk5.p` 条目，MOVE 在 `super` 之后读取官方更新后的 `contentView.translationX` 判断 0.8 阈值，UP 在 `super` 之前按最终位移判定并触发既有 `onSwipeToggleRead -> r0.onMMMenuItemSelected(id=1/2)` 动作链路，滑回阈值内则恢复原菜单状态；不消费事件，仍完整交给 `super` 和 `yk5.p` 处理。
85. Play 版 `bind()` 补齐复位逻辑：除 `contentView.translationX` 外同时复位 `menuView.translationX`（`yk5.p.c(int)` 滑动时同时平移二者），并通过反射取消 `yk5.p` 内部可能仍在运行的 `B`/`D` 关菜单动画与 `K` 待执行任务，避免刷新复用条目后动画继续覆盖位移；`applyMenuState()` 优先调用官方 `yk5.v.a(String, int)` 更新菜单文案并优先使用官方图标 id `R.id.saz` 更新图标。
86. Play 版 `wrapItemView()` 修复 `yk5.p` 构造器把 `contentView` LayoutParams 重置为 `LinearLayout.LayoutParams(-1, -2)` 的问题：外层 `p` 行高保持 `originalHeight` 后，将 `contentView` 恢复为 `MATCH_PARENT x MATCH_PARENT`，避免条目行高被压成 `wrap_content`。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 本次均未改动。
87. 版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：对齐 Play 版群助手二级页左滑动画与官方表现（仅改 Play 版）

88. 根据 Play 版 debug 日志 `wcrh_hook(20).log` 与官方/群助手对比视频分析，确认左滑已读/未读动作链路正常，剩余差异为阈值文案、图标动画和关菜单动作时机。Play 版 `PlayGroupAssistantSwipeMenu.checkThreshold()` 调整为只做图标切换动画，不再调用 `applyMenuState(container, !unread)` 修改菜单文案；菜单文案保持当前动作名，动作完成并刷新数据后再由 `bind()` / `applyMenuState()` 更新为新的动作文案。
89. Play 版 `PlayGroupAssistantSwipeMenu` 新增 `animateMenuIconSwitch()`，复刻官方 `yk5.t` / `yk5.s` / `yk5.r` 图标切换动画：图标以中心为 pivot 在 100ms 内缩放到 0.1，替换为官方目标图标，再在 100ms 内恢复到 1.0，总时长 200ms；`applyMenuState()` 在条目复用/刷新时取消残留图标动画并复位缩放比例。
90. Play 版 `handleGestureUp()` 对齐官方 `yk5.p.b()`：阈值达到后不再在抬手时立即执行 `onSwipeAction`，而是通过主线程 `Handler.postDelayed(650ms)` 延迟到官方 650ms 关菜单动画结束后再执行已读/未读动作；避免动作后 200ms 刷新触发 `bind()` 取消官方关菜单动画导致菜单提前闪回。同时按官方 `yk5.p.c(int)` 的 `M` 标记语义，达到阈值后松手即提交待执行动作，不再根据抬手时位移回滚取消。
91. 国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：补齐 Play 版群助手二级页左滑阈值时的未读角标即时预览（仅改 Play 版）

92. 对齐 Play 官方 `yk5.p.c(int)` 阈值分支的会话红点预览：`PlayGroupAssistantSwipeMenu.checkThreshold()` 在图标动画之外调用 `applyUnreadPreview()`。未读会话本次“标为已读”时立即将条目 `ChatRoomViewFactory.id_unread_mark` 与 `id_unread_count` 设为 `INVISIBLE`，对应官方 `setVisibility(4)`；已读会话本次“标为未读”时立即将 `id_unread_count` 设为可见、文字设为 `"1"`、背景设为 `DrawableMaker.getRedCircleDrawable()`，并隐藏原红点，对应官方 `setText("1")` + 红底 + 可见。
93. 预览只修改当前条目 View 的临时显示，不修改 `ChatInfoModel.unReadCount`、数据源、排序或主页面未读数。`SwipeBindData` 保存预览前 `unreadMark` / `unreadCount` 的 visibility、文案与背景快照；`ACTION_CANCEL` 时按快照恢复；`bind()` 在 Adapter 写入真实未读状态后调用 `resetUnreadPreviewVisibility()` 复位 visibility，动作执行后的 200ms 刷新会自然覆盖预览。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2026-12-31 追加：对齐 Play 版左滑预览角标样式并限制左滑期间列表纵向滚动（仅改 Play 版）

94. Play 版 `PlayGroupAssistantSwipeMenu.applyUnreadPreview()` 的“已读 → 标为未读”预览按条目样式分流：`chatRoomMuteFlag=true`（消息免打扰群）显示 `unreadCount` 红圈“1”；`chatRoomMuteFlag=false`（普通群聊）显示 `unreadMark` 红点并隐藏 `unreadCount`，与长按菜单执行已读/未读后 Adapter 刷新出的最终样式一致。
95. Play 版 `PlayGroupAssistantSwipeMenu` 增加左滑纵向滚动锁定：`beforeChildDispatch(ACTION_MOVE)` 在满足官方横向接管条件（向左且 `-dx > scaledPagingTouchSlop` 且 `-dx > |dy| * 2.19`）后标记 `verticalScrollBlocked` 并调用 `rv.stopScroll()`；`PlayChatRoomActivityHook` 的自定义 RecyclerView 覆写 `onInterceptTouchEvent()`，锁定时返回 `false` 禁止列表纵向滚动接管；`ACTION_UP` / `ACTION_CANCEL` 时 `resetGesture()` 立即解除锁定，手指离开后列表滚动与 650ms 关菜单动画并行。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：提前 Play 版左滑纵向滚动锁定时机（仅改 Play 版）

96. 根据 `wcrh_hook.log` 发现原锁定条件沿用 `yk5.p` 的 `scaledPagingTouchSlop` + `2.19` 倍数判断过晚：手势带少量向下位移时，RecyclerView 可能在锁定前已先按纵向滚动拦截并取消条目触摸，导致左滑在尚未开始移动内容时就被打断。调整 `PlayGroupAssistantSwipeMenu.maybeLockVerticalScroll()`：使用普通 `scaledTouchSlop`，当手势向左且横向位移超过 touchSlop 且不小于纵向位移（`-dx >= |dy|`），或阈值/快捷左滑状态 `thresholdTriggered` / `activeContainer` 已激活时，立即置 `verticalScrollBlocked=true` 并调用 `rv.stopScroll()`；锁定持续到 `ACTION_UP` / `ACTION_CANCEL` 才由 `resetGesture()` 解除，手指离开后即允许列表下滑，与 650ms 关菜单动画并行。国内版未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：Play 版蓝色菜单露出即锁定列表纵向滚动（仅改 Play 版）

97. Play 版 `PlayGroupAssistantSwipeMenu` 记录本次 DOWN 时 `downContentTranslationX`；`beforeChildDispatch()` 检测到 `contentView.translationX` 相对按下时向左移动超过 0.5px（即蓝色菜单已露出一点）时立即计入 `contentStarted` 并调用 `lockVerticalScroll()`；`afterChildDispatch()` 在 `yk5.p` 更新 translationX 后同样检查 `hasContentMovedDuringGesture()`，首次移动即置 `verticalScrollBlocked=true` 并 `stopScroll()`，不再仅依赖横向位移达到 touchSlop。仍只在 `ACTION_UP` / `ACTION_CANCEL` 时解除锁定。国内版未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：Play 版抬手后动画越过阈值补触发已读/未读（仅改 Play 版）

98. 修复 Play 版左滑“抬手时未到 0.8 阈值、随后 yk5.p 展开/回弹动画继续越过阈值”时 `afterChildDispatch()` 收不到 MOVE 导致已读/未读逻辑不触发的问题：`PlayGroupAssistantSwipeMenu.handleGestureUp()` 在未触发阈值且 contentView 仍有左移（translationX < -0.5f）时启动 `startPostUpThresholdWatcher()`，通过 `container.postOnAnimation` 逐帧检查 `isThresholdReached()`；动画中首次达到阈值即调用 `checkThreshold()`（图标动画、角标预览、记录 `pendingMarkAsRead`）。由于 `setAutoCloseMode(true)` 下 yk5.p 会继续自动展开、等待后自动关闭，watcher 在 `contentView.translationX >= -1f`（关菜单动画结束）或超过 1200ms 兜底时执行 `executePendingSwipeAction()`，与官方 650ms 关闭动画结束回调 yk5.k 的时机一致；ACTION_DOWN 中断旧 watcher 时若已过阈值也会补执行 pending 动作。国内版未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：Play 版左滑动画与官方阈值/动画结束时机对齐（仅改 Play 版）

99. 对照官方 unreadmode 左滑视频统一 Play 版抬手后的行为：无论抬手时已经达到阈值（`thresholdAlreadyReached=true`）还是抬手后由动画继续展开越过阈值（`false`），`handleGestureUp()` 都交给 `startPostUpThresholdWatcher()` 逐帧监听 `contentView.translationX`。已过阈值时不再用固定 650ms `Handler.postDelayed` 提交动作，而是等 translationX 真正回到 0（关闭动画完整跑完，对齐官方 yk5.p.b() 动画结束回调 yk5.k）再执行 pending 已读/未读动作；未过阈值时先等动画达到 0.8 阈值补触发 `checkThreshold()`，再等关闭动画结束执行。保留 1200ms 兜底防动画异常。移除无用的 `mainHandler` 固定延时路径；国内版未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：Play 版左滑改用官方触摸流方案并延迟手势/动画期间刷新（仅改 Play 版）

100. 移除 Play 版手搓的纵向滚动锁定：删除 `PlayChatRoomActivityHook` 自定义 RecyclerView 的 `onInterceptTouchEvent()` 覆盖及 `PlayGroupAssistantSwipeMenu` 中的 `verticalScrollBlocked` / `maybeLockVerticalScroll()` / `hasContentMovedDuringGesture()` / `shouldBlockVerticalScroll()` 等逻辑，纵向滚动锁定完全复用官方 `yk5.p`：横向位移满足 `pagingTouchSlop` + `2.19` 倍条件后由 `yk5.p` 接管并调用 `requestDisallowInterceptTouchEvent(true)`，后续下降不会打断左滑；抬手由官方调用 `requestDisallowInterceptTouchEvent(false)` 后恢复列表滚动。`dispatchTouchEvent()` 仅保留旁路观察触摸用于阈值/抬手动画判断。
101. 修复延迟刷新打断左滑触摸流与关菜单动画：`PlayChatRoomActivityHook.refreshIfActive()` 在 `rv.post` 执行时检查 `PlayGroupAssistantSwipeMenu.isSwipeBusy()`（手指按住、阈值等待、抬手关菜单动画及 pending 动作执行期间均为忙），忙时不调用 `notifyDataSetChanged()`，只置 `refreshDeferredForSwipe=true`，待 `onSwipeIdle` 回调（无 watcher 的抬手/取消、watcher 正常结束/超时/异常结束）后补做一次刷新；页面销毁时清理延迟标记。避免 `bind()` 的 `cancelSwipeAnimations()` 与 `translationX=0` 中途截断关闭动画（视频 1 动画突然加速）以及 `notifyDataSetChanged()` 换掉活跃 `yk5.p` 触摸目标导致菜单瞬间复位、后续下滑落到 `RecyclerView.onTouchEvent()` 滚动列表（视频 2 左滑被下滑打断）。
102. 增加 detached 兜底：抬手 watcher 若发现条目已被 detach 且此前已达到阈值，不再静默 `return` 丢失动作，而是执行 pending 已读/未读动作并通知 swipe idle 后补刷新。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：Play 版群助手左滑对齐官方 yk5.p 快速连续拉动与 pending 语义（仅改 Play 版）

103. 对照 Play 版官方 `yk5.p` / `yk5.k` / `unreadmode.f0` 重构 `PlayGroupAssistantSwipeMenu` 的 pending 管理：改为按 talker 建 `LinkedHashMap`（`PendingSwipeAction`）保存已读/未读动作，同一 talker 再次达到阈值直接覆盖旧值，不再把 pending 仅挂在单次 `SwipeBindData` 上；关菜单动画结束按 talker `remove` 并只提交最后一条 pending。
104. 修复同一条目快速连续拉动时序：ACTION_DOWN 只重置本轮 `thresholdTriggered` 与横向状态，不再像旧实现那样立即执行上一轮 pending；新横向手势满足官方 `pagingTouchSlop + |dx| > |dy|*2.19` 后，由官方 `yk5.p.onInterceptTouchEvent` 自行 `D.c()`/`B.c()` 取消旧动画并从 0 重算位移，旧动画结束回调不再触发；手指仍在该条目上横向手势期间禁止 watcher 把官方 `c(0)` 造成的 `translationX=0` 误判为关闭动画结束，抬手后必须等本轮展开/关闭动画再次回到 0 才提交。竖向滚动/点按不取消旧关菜单动画，也不驱动新的阈值；旧关菜单动画结束时仍按官方语义提交旧 pending。
105. `PlayGroupAssistantSwipeMenu` 增加每条目独立的 `AnimationWatcher`（IdentityHashMap）与 `isSwipeBusy()` 汇总（触摸中、watcher、pending、阈值锁任一存在即忙）；移除旧的单全局 post-up watcher 与固定 1200ms `POST_UP_ACTION_FALLBACK_MS` 提交路径，保留抬手后自动展开动画跨越 0.8 阈值补触发、关菜单回到 0 执行、异常 detached 兜底与 2000ms 超时兜底。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-01 追加：修复 Play 版快速切换已读/未读时旧快照导致的红点/数字闪烁（仅改 Play 版）

106. 根因：左滑动作提交后 `onSwipeIdle` 立即重放 `refreshIfActive()`，但官方会话通知还在合并队列里，`PlayVirtualConversationHook.chatRoomSnapshot` 仍是动作前的旧 `ChatInfoModel`；`adapter.notifyDataSetChanged()` 按旧 `item.unReadCount` 重画角标，`bind()` 又恢复 visibility，随后官方 `notify flush -> refreshSingleChatRoom()` 才更新快照，出现约 300~400ms 红点/数字闪动（已读->未读：红色1消失再出现；未读->已读：红标闪回再消失）。
107. `PlayChatRoomActivityHook` 新增 `PendingSwipeVisual`（按 username 记录本次左滑提交后的预期未读数：标已读=0、标未读=1，带 1500ms 超时）与 `inspectPendingSwipeSnapshot()` 校验。`refreshIfActive()` 在应用快照前若发现该用户 `model.unReadCount` 仍不等于预期，直接跳过本次 `notifyDataSetChanged()` 并 100ms 后重试，保持当前阈值预览不被旧快照覆盖；快照匹配后消费记录再正常绑定；超时兜底避免官方通知异常时永久不刷新。
108. `onSwipeIdle()` 不再立即 `refreshIfActive()`，改为清除延迟标记后 `scheduleRefresh(300L)`，等待官方 `notifyFlushRunnable -> refreshSingleChatRoom()` 更新快照，同时保留 `r0` hook 的 200ms 刷新经 pending 校验自动重试；`PlayGroupAssistantSwipeMenu.bind()` 日志拆分 `modelUnread/modelCount` 与实时 `liveUnread`，便于区分 Adapter 角标数据与日志中的实时查库值。国内版未改动；版本号维持 2.1.13 / versionCode 83，已编译 release 与 debug。

2027-01-01 追加：Play 版群助手左滑架构优化为复用官方 unreadmode 回调链（仅改 Play 版）

109. 重写 `PlayGroupAssistantSwipeMenu`，删除模块自建的阈值判断、逐帧 `TranslationX` 动画观察、`PendingSwipeAction` 队列、图标缩放动画、角标预览回滚、触摸拦截与抬手 watcher 整套状态机；改为每页创建一个真实官方 `unreadmode.f0(activity, null)`（通过运行时字段 `g` 注入 mContext，保证官方 e0/d0 图标懒加载不空指针），每个条目的 `yk5.p` 挂接真实 `new unreadmode.y(p, f0)`（`setOnSwipeThresholdListener`）与 `new unreadmode.a0(f0)`（`setOnMenuStateChangeListener`）。菜单项 ID 改用官方 `R.id.tp9`，`setAutoCloseMode(true)` 对齐官方 f0.c，官方 `yk5.p.c(int)` 自己做 0.8 阈值图标切换、未读角标预览与 `f0.o.put(talker, w)` 写 pending，官方 `yk5.k.run` 在 650ms 关闭动画结束后从 `f0.o.remove` 并直接调用 `m4.T(username)`（标为未读，unReadCount=1）或 `m4.b0(username)`（标为已读，unReadCount=0）。
110. 每个条目的 `yk5.p` tag 改为官方 `iq5.s`，按运行时字段名写入 `m=username`、`g=未读角标 TextView`、`a=头像 ImageView`；`bind()` 对齐官方 f0.h，只更新 `setPosition` / `setSwipeEnable(true)` / 菜单标题与图标，不再取消 yk5.p 动画、不再清零 translationX，也不再调用模块自建的 `onSwipeAction`（Play 版 `onSwipeToggleRead` 保留为空实现仅维持共用 Adapter 接口兼容）。
111. Play 版角标按已确认方案统一成官方可识别的单个 TextView：`ChatRoomRecyclerViewAdapter` 仅在 `swipeMenu is PlayGroupAssistantSwipeMenu` 时把 `unreadMark` 设为 `GONE`，用 `unreadCount` 同时承担红点/数字显示（未读>0 显示红圈和数字/99+ 省略号，已读设为 INVISIBLE 清空文字）；国内版走原双角标分支保持不变。
112. `PlayChatRoomActivityHook` 移除左滑按钮回调里自建的 `r0.onMMMenuItemSelected` 调用与 `toggleConversationReadUnread()`，改为 hook 官方 `m4.T(String)` / `m4.b0(String)`：在官方写入前读取该会话当前 `c1()` 未读数，只有未读数实际将变化时调用 `markPendingSwipeVisual` 记录预期 0/1，供 `refreshIfActive()` 校验旧快照；hook 官方 `yk5.k.run` after 后通知 `PlayGroupAssistantSwipeMenu.onOfficialCommitFinished()` 触发 idle 检查。`isSwipeBusy()` 简化为“手指按住或官方 `f0.o` pending 非空”；`onRecyclerTouchEvent()` 只记录 DOWN/UP/CANCEL；`onSwipeIdle()` 补做延迟刷新的延时从 300ms 调整为 100ms（仍由 pending 预期未读数校验兜底旧快照，避免闪动）；`refreshIfActive` 保留忙时延后与旧快照跳过。国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-02 追加：修复 Play 版官方左滑监听接入与 iq5.s 实例创建（仅改 Play 版）

113. 修复 `attachOfficialListeners()` 的 void 反射误判：`yk5.p.setOnSwipeThresholdListener(yk5.g)` / `setOnMenuStateChangeListener(yk5.b)` 均为 void 方法，`Method.invoke()` 成功也返回 null，旧代码的 `invoke(...) ?: throw` 会误报“not found”并在设置完 `L` 后抛异常，导致 `I` 从未写入。现改为直接写运行时字段 `L=unreadmode.y`、`I=unreadmode.a0`（失败时再退回直接 invoke setter 且不检查返回值），日志分别输出 `official L set` / `official I set` 与汇总 `official listeners attached ... L=true I=true`。
114. 实机 dex 的 `iq5.s` 确认无 `<init>` 构造器（MT 反编译无 direct methods），`iq5.s` 字段 `a`(ImageView)/`g`(TextView)/`m`(String) 与源码一致。`ensureOfficialViewHolder()` 改为 `allocateInstanceWithoutConstructor()`：优先尝试无参构造器，缺失时通过 `sun.misc.Unsafe.theUnsafe.allocateInstance(iq5.s)` 分配空对象，再写入 `m/g/a` 三个字段并设置 `container.tag`；日志输出 `create official iq5.s tag ok via Unsafe`。
115. 本次仅修改 `PlayGroupAssistantSwipeMenu.kt`；国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-02 追加：Play 版左滑已读/未读补齐官方服务端同步副作用（仅改 Play 版）

116. 问题定位：官方 `yk5.k.run` 只调用本地 `m4.T/b0`，不会上传服务器；Play 版官方 `com.tencent.mm.ui.conversation.r0.java` 的长按标未读还调用 `ae0.v.Jj(true, username, true)` 与 `modelsimple.g1.J(username, 13)`，标已读还调用 `notification.x.h(username)`、`modelsimple.g1.J(username, 1)`、`ae0.v.Jj(true, username, false)`、`modelgetchatroommsg.f.d().b(username)`、`q30.o4.Oj(username)`。当前左滑只复用 `yk5.k`，因此只改本地，另一台设备不同步。

117. `PlayChatRoomActivityHook` 为 `yk5.k.run` 补充 before/after 作用域，并在 `m4.T` / `m4.b0` 的 after hook 中仅记录本次 `k.run` 内实际返回成功的 username 与操作（13=标未读，1=标已读）；`k.run` 结束后按 `r0.java` 的官方顺序反射调用上述同步/附带清理方法，每个步骤独立 try/catch 记录日志，不直接调用 `r0.onMMMenuItemSelected`，避免重复执行本地 `m4.T/b0`。

118. 本次仅修改 `PlayChatRoomActivityHook.kt` 与更新记录；国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-02 追加：Play 版群助手免打扰群红点、非免打扰群数字角标（仅改 Play 版）

119. `ChatRoomRecyclerViewAdapter` 的 Play 分支统一复用官方 `iq5.s.g` 对应的单个 `unreadCount` TextView：新增 `applyPlayUnreadBadge()`，`chatRoomMuteFlag == false`（免打扰）且未读>0 时设为 10dp×10dp 红点、空文字、可见；`chatRoomMuteFlag == true`（非免打扰）且未读>0 时恢复 18dp×18dp 红圈并显示数字（>99 为 `…`）；未读为 0 时清空文字、透明背景并 INVISIBLE；`unreadMark` 继续 GONE，国内版原双角标分支不动。

120. 为完全消除免打扰群左滑标未读预览时官方 `yk5.p.c(int)` 把 `iq5.s.g` 写成数字 `1` 的中间态：`PlayChatRoomActivityHook` 新增 `yk5.p.c(int)` after hook，仅当 `iq5.s.g` 可见且文本为 `1`、官方 `f0.o` pending 动作为 `MARK_AS_UNREAD`（`PlayGroupAssistantSwipeMenu.isOfficialPendingMarkAsUnread` 读取 `unreadmode.w.b`，ordinal/name 双重判断）、且 `PlayVirtualConversationHook.isConversationMuted(username)` 为 true 时，重设为 10dp 红点空文字；不修改官方 pending、`yk5.k.run` 与服务端同步逻辑。

121. 本次仅修改 `ChatRoomRecyclerViewAdapter.kt`（Play 分支与共享 helper）、`PlayGroupAssistantSwipeMenu.kt`、`PlayChatRoomActivityHook.kt`、`PlayVirtualConversationHook.kt`（`isConversationMuted` 改为 internal 供预览 hook 复用）；国内版 `CnGroupAssistantSwipeMenu`、`ChatRoomActivityHook` 未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。

2027-01-02 追加：修复 Play 版角标相对头像位置偏移（仅改 Play 版）

122. 根因：Play 分支把 `unreadCount` 的布局锚点 `unreadMark` 设为 `View.GONE`，导致 `RelativeLayout` 解析 `ALIGN_RIGHT` / `ALIGN_TOP` 时丢失 `unreadMark` 自身的 `marginTop=5dp` / `marginRight=7dp`，`unreadCount` 落到 `avatarContainer` 右上角，整体相对设计位置上移 5dp、右移 7dp，红点/数字因此悬在头像右上方外侧。现将 Play 分支 `holder.unreadMark.visibility` 由 `View.GONE` 改为 `View.INVISIBLE`：`unreadMark` 保持透明不显示，但继续参与布局作为 `unreadCount` 的锚点，恢复 `marginTop=5dp`、`marginRight=7dp` 的定位。该修改同时覆盖列表角标和左滑预览共用的 `unreadCount`；国内版未改动；版本号维持 2.1.13 / versionCode 83，已重新编译 release 与 debug 两个 APK。
