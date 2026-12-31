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
