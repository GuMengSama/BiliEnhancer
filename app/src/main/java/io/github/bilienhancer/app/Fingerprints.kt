package io.github.bilienhancer.app

import io.github.bilienhancer.core.ADD_HEADER
import io.github.bilienhancer.core.APP_LIST_UPLOAD
import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.AutoRefresh
import io.github.bilienhancer.core.BILI_CALL_EXECUTE
import io.github.bilienhancer.core.BUGLY_USER_DATA
import io.github.bilienhancer.core.KMP_CARRIER
import io.github.bilienhancer.core.UI_REPORT_BODY
import io.github.bilienhancer.core.HEARTBEAT_CTOR
import io.github.bilienhancer.core.INFO_EYES_UPLOAD
import io.github.bilienhancer.core.INSTALLED_APPS
import io.github.bilienhancer.core.CRASH_TRACKS
import io.github.bilienhancer.core.KNEURON_PAGE_VIEW
import io.github.bilienhancer.core.SharePrivacy
import io.github.bilienhancer.core.DEVICE_INFO_REPORT
import io.github.bilienhancer.core.DEVICE_META
import io.github.bilienhancer.core.FINGERPRINT_DATA
import io.github.bilienhancer.core.FINGERPRINT_UPLOAD
import io.github.bilienhancer.core.FakeWifi
import io.github.bilienhancer.core.FullscreenRelate
import io.github.bilienhancer.core.INSTALLED_APP_BITS
import io.github.bilienhancer.core.KMP_DEVICE_META
import io.github.bilienhancer.core.KMP_EVENT_CTOR
import io.github.bilienhancer.core.KMP_PUBLIC_FIELDS
import io.github.bilienhancer.core.KMP_STORED_EVENT_CTOR
import io.github.bilienhancer.core.RISK_COLLECT
import io.github.bilienhancer.core.SHUMENG_SWITCH
import io.github.bilienhancer.core.LiveDoubleTap
import io.github.bilienhancer.core.LiveFollowCard
import io.github.bilienhancer.core.MEMBER_CHECK
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.NEURON_EVENT_FIELDS
import io.github.bilienhancer.core.NEURON_LOGGER_INFO
import io.github.bilienhancer.core.NEURON_PUBLIC_FIELDS
import io.github.bilienhancer.core.STORY_SHOWN_IDS
import io.github.bilienhancer.core.NEURONS_PAGE_VIEWS
import io.github.bilienhancer.core.NEURONS_REPORT_FULL
import io.github.bilienhancer.core.NEURONS_TRACK
import io.github.bilienhancer.core.NewPage
import io.github.bilienhancer.core.PLAY_REPORT
import io.github.bilienhancer.core.PlaySpeed
import io.github.bilienhancer.core.QualityRanges
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.STARTUP_APP_LIST_PROBE
import io.github.bilienhancer.core.STORED_EVENT_CTOR
import io.github.bilienhancer.core.WIDGET_SHOWN
import io.github.bilienhancer.core.oldWindowStep
import io.github.bilienhancer.core.storyBarStart
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher

typealias Fingerprint = FindMethod.() -> Unit

object Fingerprints {
    val all: Map<String, Fingerprint> = buildMap {
        put(QualityRanges.strategy.id) {
            matcher {
                declaredClass { usingStrings("auto quality range updated:") }
                paramCount(0)
                returnType("kotlin.ranges.ClosedRange")
            }
        }
        put(QualityRanges.initial.id) {
            matcher {
                declaredClass { usingStrings("auto quality range updated:") }
                paramCount(1)
                returnType("int")
            }
        }
        // f(boolean) and h(boolean) share the (boolean)->void shape; anchor each on its unique caller.
        put(QualityRanges.switching.id) {
            matcher {
                declaredClass { usingStrings("auto quality range updated:") }
                paramTypes("boolean")
                returnType("void")
                callerMethods { add { usingStrings("switch quality success: ") } }
            }
        }
        put(QualityRanges.trialing.id) {
            matcher {
                declaredClass { usingStrings("auto quality range updated:") }
                paramTypes("boolean")
                returnType("void")
                callerMethods { add { declaredClass { usingStrings("TheseusPlayerVipQualityTrialService") } } }
            }
        }
        put(QualityRanges.marked.id) {
            matcher {
                modifiers(Modifier.STATIC)
                paramCount(1)
                callerMethods { add { usingStrings("QualityListPanel.ui.<anonymous> (") } }
                invokeMethods { add { name("isBlank") } }
            }
        }
        put(QualityRanges.legacy.id) {
            matcher {
                val flow = "kotlinx.coroutines.flow.MutableStateFlow"
                paramTypes("boolean", flow, flow, "kotlin.jvm.internal.Ref\$BooleanRef", "kotlin.jvm.internal.Ref\$ObjectRef",
                    null, null, null, "float", "boolean", "boolean")
                modifiers(Modifier.STATIC)
                returnType("void")
            }
        }
        put(NewPage.progress.id) {
            matcher {
                name("invokeSuspend")
                invokeMethods { add { name("<init>"); declaredClass { usingStrings("PlayerSeekPreviewRequest(cid=") } } }
            }
        }
        put(NewPage.flatTrack.id) { matcher { flatTrack() } }
        put(NewPage.roundTrack.id) { matcher { roundTrack() } }
        put(NewPage.bar.id) {
            matcher {
                name("invoke")
                paramCount(1)
                invokeMethods {
                    add { flatTrack() }
                    add { roundTrack() }
                }
            }
        }
        put(NewPage.line.id) {
            matcher {
                declaredClass { methods { add { name("<init>"); callerMethods { add { usingStrings("SimpleProgressContent (") } } } } }
                name("invoke")
                paramCount(1)
            }
        }
        put(NewPage.menu.id) {
            matcher {
                localMenuItems()
                invokeMethods { add { declaredClass("androidx.compose.runtime.MutableState"); name("setValue") } }
            }
        }
        put(NewPage.menuClick.id) {
            matcher {
                localMenuItems()
                paramCount(1)
                returnType("void")
            }
        }
        put(NewPage.fullMenu.id) {
            matcher {
                paramTypes("boolean", "kotlin.jvm.functions.Function0")
                returnType("androidx.compose.runtime.internal.ComposableLambda")
            }
        }
        put(NewPage.fullMenuLayout.id) { matcher { usingStrings("FullscreenSettingsPanel (") } }
        put(oldWindowStep.id) {
            matcher {
                name("run")
                invokeMethods {
                    add { name("getBufferedPosition") }
                    add { name("setSecondaryProgress") }
                    add { name("postDelayed") }
                }
            }
        }
        put(storyBarStart.id) {
            matcher {
                name("onStart")
                paramTypes("int")
                returnType("void")
                usingStrings("StorySeekBar", "onStart: aid=")
            }
        }
        put(NewPage.window.id) {
            matcher {
                declaredClass { usingStrings("player.miniplayer.destroy.0.click") }
                paramCount(1)
                returnType("void")
                invokeMethods { add { declaredClass("androidx.compose.runtime.MutableState"); name("setValue") } }
            }
        }
        put(NewPage.windowContent.id) { matcher { usingStrings("miniplayer.MiniPlayerContent (") } }
        put(NewPage.windowBar.id) { matcher { usingStrings("theseus2.miniplayer.ProgressBar (") } }
        put(NewPage.endState.id) {
            matcher {
                declaredClass { usingStrings("UGCEndPageUiState(scene=") }
                name("<init>")
                val text = "java.lang.String"
                paramTypes(null, null, null, text, text, "java.util.List",
                    "boolean", "boolean", text, null, null, null, "boolean", "float", "float", null)
            }
        }
        put(NewPage.endCountdown.id) { matcher { endCountdown("host=cmp platform=", " stage=cancel currentAid=") } }
        put(NewPage.oldEndCountdown.id) { matcher { endCountdown("host=legacy stage=cancel currentAid=") } }
        put(NewPage.bangumiEnd.id) {
            matcher {
                usingStrings("pgc.player.player-endpage.0.show")
                paramTypes(null, "kotlin.coroutines.Continuation")
            }
        }
        put(NewPage.bangumiEndCards.id) {
            matcher {
                declaredClass { usingStrings("pgc.player.player-endpage.recommend.click", "pgc.pgc-video-detail.hookup-full-cancel.0.click") }
                paramCount(0)
                returnType("java.util.List")
            }
        }
        put(FullscreenRelate.shown.id) {
            matcher {
                paramCount(1)
                returnType("boolean")
                invokeMethods { add { name("getCloudConfig") } }
                callerMethods { add { declaredClass { superClass("android.widget.LinearLayout") } } }
            }
        }
        put(FullscreenRelate.newContent.id) {
            matcher {
                usingStrings("kmp_theseus_player_full_relates")
                paramCount(0)
                returnType("kotlin.jvm.functions.Function3")
            }
        }
        put(NewPage.title.id) { matcher { usingStrings("ugcheadline.HeadlineTitleText (") } }
        put(PlaySpeed.pressSpeed.id) { matcher { androidPressSpeed() } }
        put(PlaySpeed.kmpPressSpeed.id) { matcher { kmpPressSpeed() } }
        // The two config classes are twins, told apart by who reads the group.
        put(PlaySpeed.group.id) { speedGroup { androidPressSpeed() } }
        put(PlaySpeed.kmpGroup.id) { speedGroup { invokeMethods { add { name("getScriptPace") } } } }
        put(PlaySpeed.frameRate.id) {
            matcher {
                declaredClass { usingStrings("united_player_archive_info", "script_pace") }
                paramTypes("float")
                returnType("boolean")
            }
        }
        put(PlaySpeed.kmpFrameRate.id) {
            matcher {
                paramTypes("float")
                returnType("boolean")
                modifiers(Modifier.STATIC)
                callerMethods { add { usingStrings("reset 3x speed for target quality=") } }
            }
        }
        put(PlaySpeed.press.id) {
            matcher {
                usingStrings("do vibrate caused some exceptions", "TripleSpeedService")
                name("onLongPress")
                paramCount(1)
            }
        }
        put(PlaySpeed.kmpPress.id) {
            matcher {
                paramCount(0)
                returnType("java.lang.Float")
                invokeMethods { add { kmpPressSpeed() } }
            }
        }
        put(PlaySpeed.touch.id) {
            matcher {
                usingStrings("mGestureDetector")
                name("dispatchTouchEvent")
                paramTypes("android.view.MotionEvent")
            }
        }
        put(PlaySpeed.kmpTouch.id) {
            matcher {
                usingStrings("TheseusPlayerGesture", "Down listener failed")
                paramTypes(null, "long", "long", "int", "long")
                returnType("boolean")
            }
        }
        put(WIDGET_SHOWN.id) {
            matcher {
                declaredClass {
                    modifiers(Modifier.ABSTRACT)
                    interfaces { add("androidx.lifecycle.LifecycleOwner") }
                }
                name("onWidgetShow")
                paramCount(1)
                returnType("void")
            }
        }
        put(MEMBER_CHECK.id) {
            matcher {
                usingStrings("check vip user info: ")
                modifiers(Modifier.STATIC)
                paramCount(1)
            }
        }
        put(FakeWifi.reachabilityCurrent.id) {
            overrideOf("getCurrentState", { usingStrings("KReachability") })
        }
        put(FakeWifi.mossNetType.id) {
            matcher {
                declaredClass { mossNetworkMetadata() }
                name("getNetType")
                paramCount(0)
                returnType { usingStrings("CELLULAR") }
            }
        }
        put(FakeWifi.mossCellular.id) {
            matcher {
                declaredClass { mossNetworkMetadata() }
                name("getCellular")
                paramCount(0)
                returnType { usingStrings("C_5G") }
            }
        }
        put(FakeWifi.mossTfType.id) {
            matcher {
                declaredClass { mossNetworkMetadata() }
                name("getTfType")
                paramCount(0)
                returnType { usingStrings("U_CARD") }
            }
        }
        put(FakeWifi.javaMossNetworkHeader.id) {
            matcher {
                paramCount(0)
                returnType("byte[]")
                modifiers(Modifier.STATIC)
                invokeMethods {
                    add {
                        name("reqNetwork")
                        paramCount(0)
                    }
                }
            }
        }
        put(FakeWifi.restNetworkHeader.id) {
            matcher {
                usingStrings("net.quality.header.mode")
                paramTypes("java.lang.String", "java.lang.String")
                returnType("byte[]")
            }
        }
        put(FakeWifi.runtimeHelperNet.id) {
            matcher {
                declaredClass {
                    methods {
                        add { name("reqNetwork") }
                        add { name("accessKey") }
                    }
                }
                name("net")
                paramCount(0)
                returnType("int")
            }
        }
        put(FakeWifi.ijkManagerState.id) {
            overrideOf("getNetworkState", { usingStrings("IJKNetworkManager initialized") })
        }
        put(FakeWifi.ijkUtilsState.id) {
            matcher {
                name("getNetworkState")
                paramTypes("android.content.Context")
                returnType { usingStrings("WIFI_METERED") }
                modifiers(Modifier.STATIC)
            }
        }
        put(FakeWifi.ijkUtilsType.id) {
            matcher {
                name("getNetworkType")
                paramTypes("android.net.NetworkCapabilities")
                returnType { usingStrings("WIFI_METERED") }
                modifiers(Modifier.STATIC)
            }
        }
        put(FakeWifi.ijkMonitorType.id) {
            matcher {
                declaredClass { usingStrings("ijk_java_monitor") }
                name("getActiveNetworkInfoType")
                paramCount(0)
                returnType("int")
            }
        }
        put(FakeWifi.playerNetworkBadge.id) {
            matcher {
                name("getNetworkClassName")
                paramTypes("android.net.NetworkInfo")
                returnType("java.lang.String")
                modifiers(Modifier.STATIC)
                callerMethods { add { usingStrings("PlayerNetworkTextWidget") } }
            }
        }
        put(AdapterKind.MOSS.id) {
            matcher {
                usingStrings("Handler is null for ", "Building IgnetChain with ")
                paramCount(5)
            }
        }
        put(point("com.bilibili.teenagersmode.TeenagersMode", "showDialogIfNeed", "android.app.Activity")) {
            matcher {
                declaredClass { usingStrings("Teenagers mode init.", "refresh enable state failed, keep device-level approximation") }
                paramTypes("android.app.Activity")
                returnType("void")
            }
        }
        put(point(UPDATE_HELPER, "checkUpdateInStartup", "android.app.Activity", "tv.danmaku.bili.update.api.updater.IUpdater")) {
            matcher {
                declaredClass { usingStrings("prefs.key.last.run.version") }
                paramTypes("android.app.Activity", null)
                returnType("void")
                modifiers(Modifier.STATIC)
            }
        }
        put(point(UPDATE_HELPER, "getExistingForceUpdate", "android.app.Activity")) {
            matcher {
                declaredClass { usingStrings("prefs.key.last.run.version") }
                paramTypes("android.app.Activity")
                returnType("bolts.Task")
            }
        }
        put(point(MAIN_DIALOG_MANAGER, "addDialog", "$MAIN_DIALOG_MANAGER\$DialogManagerInfo", "android.content.Context")) {
            matcher { usingStrings("main_dialog.gr_control_priority", "ff_main_dialog_gr_control") }
        }
        put(point(MAIN_RESOURCE_MANAGER, "d", "int", "java.util.List")) {
            matcher {
                declaredClass { usingStrings("MainResourceManager", "action://game_center/home/menu") }
                usingStrings("bilibili://game_center/home", "common", "game")
                paramTypes("int", "java.util.List")
                returnType("java.util.List")
                modifiers(Modifier.STATIC)
            }
        }
        put(point(MAIN_RESOURCE_MANAGER, "e", "int", "java.util.List")) {
            matcher {
                declaredClass { usingStrings("MainResourceManager") }
                usingStrings("bilibili://mall/home", "bilibili://mall/homepage")
                paramTypes("int", "java.util.List")
                returnType("java.util.List")
                modifiers(Modifier.STATIC)
            }
        }
        put(point(SPLASH_SELECT, "loadSplashForShowInner", "boolean", "tv.danmaku.bili.splash.ad.model.SplashSource")) {
            matcher {
                usingStrings("loadSplashForShowInner, isPreload = ")
                paramTypes("boolean", null)
            }
        }
        put(point(PEGASUS_RESPONSE, "<init>", "java.util.List", "n120", "com.bilibili.pegasus.data.interestchoose.InterestChoose")) {
            matcher {
                declaredClass { usingStrings("PegasusResponse(items=") }
                name("<init>")
                paramTypes("java.util.List", null, null)
            }
        }
        // No other method in the app holds all three keys of the pause-ad request's report map.
        put(
            point(
                PAUSED_PAGE_API, "c",
                "long", "long", "com.bapis.bilibili.app.viewunite.v1.KTabType", "java.lang.String", "int", "long", "long", "int", "int",
                "boolean", "java.util.List", "int", "java.lang.String", "java.lang.String", "kotlin.jvm.functions.Function2",
                "kotlin.coroutines.jvm.internal.ContinuationImpl",
            ),
        ) {
            matcher {
                usingStrings("player_is_vertical", "has_popover", "play_pause")
                paramCount(16)
                returnType("java.lang.Object")
            }
        }
        // attach reads the saved mute flag and the mini-program ad keys; saveInstanceState writes the flag but no mp_ key.
        put(point("com.bilibili.ad.reward.RewardAdDisplay", "attach", "android.os.Bundle")) {
            matcher {
                usingStrings("reward_ad_display_muted", "mp_position_id")
                paramTypes("android.os.Bundle")
                returnType("void")
            }
        }
        put(point("com.bilibili.video.story.action.service.StorySeasonIaaCoordinator", "onEvent", "com.bilibili.gripper.api.ad.reward.RewardAdEpisodeSessionEvent")) {
            matcher {
                usingStrings("placement.access_ready", " action=await_user_navigation")
                name("onEvent")
                paramCount(1)
                returnType("void")
            }
        }
        // The view model's only other void methods with one parameter start no coroutine.
        put(point("kntr.app.ad.func.reward.vm.q", "g", "kntr.app.ad.func.reward.vm.h")) {
            matcher {
                declaredClass { usingStrings("display reporting failed: ", "effectiveSource is null when calculating source string") }
                paramCount(1)
                returnType("void")
                invokeMethods { add { name("launch\$default") } }
            }
        }
        put(point("kntr.app.ad.biz.story.season.StorySeasonIaaCoordinator\$recover\$1", "invokeSuspend", "java.lang.Object")) {
            matcher {
                usingStrings("story_stream_check", "stream_missing", "reload_returned")
                name("invokeSuspend")
                paramCount(1)
            }
        }
        // MallPlayerSeekWidget3 is a copy of this class with the same logs, but not the stretch message.
        put(point(SEEK_WIDGET, "bindPlayerContainer", PLAYER_CONTAINER)) {
            matcher {
                declaredClass {
                    usingStrings("seek ui style: parent is not ConstraintLayout, skip stretch", "cancel stopTrackingTouch cause of not seeking")
                }
                name("bindPlayerContainer")
                paramCount(1)
                returnType("void")
            }
        }
        // The base class of every function widget starts its lifecycle in this method and nothing else does it for an abstract LifecycleOwner.
        put(point(FUNCTION_WIDGET, "onWidgetShow")) {
            matcher {
                declaredClass {
                    modifiers(Modifier.ABSTRACT)
                    interfaces { add("androidx.lifecycle.LifecycleOwner") }
                }
                name("onWidgetShow")
                paramCount(0)
                returnType("void")
                usingFields {
                    add {
                        field {
                            declaredClass("androidx.lifecycle.Lifecycle\$Event")
                            name("ON_RESUME")
                        }
                        usingType(UsingType.Read)
                    }
                }
            }
        }
        put(point("$SPLASH_MODEL.SplashListResponse", "getSplashList")) { splashGetter("SplashListResponse(maxCount=", "list") }
        put(point("$SPLASH_MODEL.SplashListResponse", "getStrategyList")) { splashGetter("SplashListResponse(maxCount=", "show") }
        put(point("$SPLASH_MODEL.SplashShowResponse", "getStrategyList")) { splashGetter("SplashShowResponse(strategyList=", "show") }
        put(SettingsPoints.MINE_SECTIONS_UPDATE.id) {
            matcher {
                declaredClass { usingStrings("HomeUserCenterFragment", "activity://main/preference", "game_tips_read_group_ids") }
                usingStrings("activity://main/preference", "game_tips_read_group_ids", "moveCursor=")
                paramCount(1)
                returnType("void")
            }
        }
        put(SettingsPoints.BLROUTER_ROUTE_TO.id) {
            matcher {
                declaredClass { usingStrings("blrouter.onCreate", "blrouter.onPostCreate") }
                name("routeTo")
                paramTypes(null, "android.content.Context")
                modifiers(Modifier.STATIC)
            }
        }
        put(SettingsPoints.MAIN_FRAME_VIEW_CREATED.id) {
            overrideOf(
                "onViewCreated",
                { usingStrings("syncToolBarAvatar, from = ", "tryReportDefaultSearchWordShow, error, home page not visible") },
                "android.view.View",
                "android.os.Bundle",
            )
        }
        put(point(IJK_P2P, "getInstance", "android.content.Context", "java.lang.String", "$IJK_P2P\$OnlineConfigProvider")) {
            matcher {
                declaredClass { usingStrings("P2P construct failed, context null !!", "ks-sh-tracker-02.biliapi.net") }
                paramTypes("android.content.Context", "java.lang.String", null)
                modifiers(Modifier.STATIC)
            }
        }
        put(point(LIB_BILI, "d", "long", "$LIB_BILI_PACKAGE.Rt")) {
            matcher {
                declaredClass { usingEqStrings(listOf("bili", "AES")) }
                paramTypes("long", null)
                returnType("void")
                modifiers(Modifier.STATIC or Modifier.NATIVE)
            }
        }
        put(point(LIVE_P2P_TYPE, "create", "int")) {
            matcher {
                declaredClass { usingStrings("P2PType{ from:") }
                paramTypes("int")
                modifiers(Modifier.STATIC)
                usingNumbers(8192, 4096)
            }
        }
        put(point(LIVE_P2P_TYPE, "createTo", "int")) {
            matcher {
                declaredClass { usingStrings("P2PType{ from:") }
                paramTypes("int")
                modifiers(Modifier.STATIC)
                usingNumbers(13, 14)
            }
        }
        put(AutoRefresh.recommend.id) {
            matcher {
                usingStrings("start auto refresh, refresh:")
                paramCount(1)
                returnType("void")
            }
        }
        put(AutoRefresh.recommendBack.id) {
            matcher {
                usingStrings("skip back refresh, in cooldown")
                name("invokeSuspend")
            }
        }
        // Only the old page also has the check that logs this. Both methods read the interval by the same key.
        put(AutoRefresh.hotInterval.id) {
            matcher {
                declaredClass { usingStrings("hit default auto refresh, current time:") }
                usingStrings("pegasus.hot_auto_refresh_second")
                paramCount(0)
                returnType("long")
            }
        }
        put(AutoRefresh.newHotInterval.id) {
            matcher {
                usingStrings("pegasus.hot_auto_refresh_second")
                modifiers(Modifier.STATIC)
                paramCount(0)
                returnType("long")
            }
        }
        put(AutoRefresh.live.id) {
            matcher {
                usingStrings("AutoScatterRefreshHelper", " , Scatter bean is: ")
                paramTypes("kotlin.jvm.functions.Function0")
                returnType("void")
            }
        }
        put(AutoRefresh.liveRank.id) {
            matcher {
                usingStrings("presenter tryRefreshTopRank timeValid = ")
                name("invokeSuspend")
            }
        }
        put(AutoRefresh.newLive.id) {
            matcher {
                usingStrings("LiveTabStateHolder", "auto refresh, hidden ")
                paramCount(1)
                returnType("void")
            }
        }
        put(AutoRefresh.liveVideos.id) {
            matcher {
                usingStrings("delayRefreshFeedList delayedRefreshTime:")
                paramCount(0)
                returnType("void")
            }
        }
        put(LiveFollowCard.oldRoom.id) {
            matcher {
                usingStrings("tryEnqueueFollowCard = ", "tryEnqueueFollowCard hasGuideView = ")
                paramTypes("int")
                returnType("void")
            }
        }
        put(LiveFollowCard.newRoom.id) {
            matcher {
                usingStrings("already shown in this room, skip follow card, source=")
                paramTypes(null, "int")
                returnType("void")
            }
        }
        put(LiveFollowCard.sentCard.id) {
            matcher {
                declaredClass { usingStrings("LiveRoomCardViewModel", "onCardFollowStatusChanged uid=") }
                paramTypes("int", "boolean")
                returnType("void")
            }
        }
        put(LiveDoubleTap.playerTouch.id) {
            matcher {
                name("onTouch")
                paramTypes("android.view.MotionEvent")
                returnType("void")
                invokeMethods { add { declaredClass("android.view.ViewConfiguration"); name("getDoubleTapTimeout") } }
            }
        }
        put(LiveDoubleTap.nativePause.id) { matcher { usingStrings("live_room_double_click_pause", "allowCancelLiveDoubleClickPause") } }
        // The only method that stamps the time and sends event 11 with a pair of zeros.
        put(LiveDoubleTap.oldLike.id) {
            matcher {
                declaredClass { usingStrings("LiveRoomPlayerViewModel") }
                paramCount(0)
                returnType("void")
                usingNumbers(11)
                invokeMethods {
                    add { declaredClass("android.os.SystemClock"); name("uptimeMillis") }
                    add { declaredClass("kotlin.Pair"); name("<init>") }
                }
            }
        }
        // Bilibili's other player bridge has the same method, which logs under another tag.
        put(LiveDoubleTap.oldToggle.id) {
            matcher {
                usingEqStrings(listOf("togglePlay", "AbsBusinessWorker"))
                paramCount(0)
                returnType("void")
            }
        }
        // Its sibling that removes a listener takes no priority.
        put(LiveDoubleTap.addListener.id) {
            matcher {
                declaredClass { usingStrings("LiveRoomGestureDispatcher") }
                usingStrings("LiveRoomGestureDispatcher")
                paramTypes(null, "int")
                returnType("void")
            }
        }
        // The listener's tap up has the same shape and likes too, but only after the double tap: it can answer false.
        put(LiveDoubleTap.newLike.id) {
            matcher {
                declaredClass {
                    fields { add { type("long") } }
                    methods { add { name("onCancel"); paramCount(0) } }
                }
                paramCount(1)
                returnType("boolean")
                usingNumbers(800L)
                opNames(listOf("iget-wide", "iget-wide", "cmp-long", "const/4", "if-gtz", "return"))
            }
        }
        put(LiveDoubleTap.newBlocked.id) {
            matcher {
                declaredClass { usingStrings("LivePlayerControlService", "bindTimeShiftConflictNotifier") }
                usingStrings("player operation blocked: link RTC rendering videoLink=")
                paramCount(0)
                returnType("boolean")
            }
        }
        // The class's other plain actions emit into a flow, which takes an argument.
        put(LiveDoubleTap.newToggle.id) {
            matcher {
                declaredClass { usingStrings("LivePlayerControlService", "bindTimeShiftConflictNotifier") }
                paramCount(0)
                returnType("void")
                invokeMethods { add { paramCount(0); returnType("void") } }
            }
        }
        put(point("com.bilibili.lib.infoeyes.InfoEyesManager", "report2", "boolean", "java.lang.String", Array<String>::class.java.name)) {
            matcher {
                name("report2")
                usingStrings("TaskId can't be empty")
                paramTypes("boolean", "java.lang.String", "java.lang.String[]")
                returnType("void")
            }
        }
        put(point("com.bilibili.lib.infoeyes.v2.InfoEyesEventV2", "c")) {
            matcher {
                declaredClass { methods { add { name("<init>"); paramTypes("java.lang.String", "java.lang.String", "java.lang.String[]", "boolean") } } }
                usingStrings("is_force", "tab_name", "query_string")
                paramCount(0)
                returnType("java.lang.String")
            }
        }
        put(INFO_EYES_UPLOAD.id) {
            matcher {
                usingStrings("infoeyes-events", "Content-Encoding")
                paramTypes("java.util.List")
                returnType("void")
            }
        }
        put(BUGLY_USER_DATA.id) {
            matcher {
                declaredClass { methods { add { name("addExtra") } } }
                name("putUserData")
                paramTypes(*BUGLY_USER_DATA.params.toTypedArray())
                returnType("void")
            }
        }
        for (target in listOf(SharePrivacy.bundleTrack, SharePrivacy.linkTrack, SharePrivacy.appendUri)) {
            put(target.id) {
                matcher {
                    if (target == SharePrivacy.appendUri) declaredClass { usingStrings("share_session_id=") }
                    name(target.name)
                    paramTypes(*target.params.toTypedArray())
                    modifiers(Modifier.STATIC)
                }
            }
        }
        put(SharePrivacy.kmpCopy.id) {
            matcher {
                usingStrings("copyToClipBoard: 复制成功, content=")
                // The text, and since 9.25 a continuation.
                paramCount(1..2)
            }
        }
        put(NEURONS_REPORT_FULL.id) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name("report")
                paramTypes(*NEURONS_REPORT_FULL.params.toTypedArray())
                modifiers(Modifier.STATIC)
            }
        }
        put(NEURONS_TRACK.id) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name("trackT")
                paramTypes(*NEURONS_TRACK.params.toTypedArray())
                modifiers(Modifier.STATIC)
            }
        }
        for (track in CRASH_TRACKS) put(track.id) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name(track.name)
                paramTypes(*track.params.toTypedArray())
                modifiers(Modifier.STATIC)
            }
        }
        for (pageView in NEURONS_PAGE_VIEWS) put(pageView.id) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name("reportPageView")
                paramTypes(*pageView.params.toTypedArray())
                modifiers(Modifier.STATIC)
            }
        }
        put(point(NEURONS, "reportClick", "boolean", "java.lang.String", "java.util.Map")) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name("reportClick")
                paramTypes("boolean", "java.lang.String", "java.util.Map")
                modifiers(Modifier.STATIC)
            }
        }
        for ((level, name) in listOf(3 to "d", 4 to "i")) {
            put(point(BLOG, name, "java.lang.String", "java.lang.String")) {
                matcher {
                    declaredClass {
                        methods {
                            add { name("zippingLogFilesByDate") }
                            add { name("addExtraDirForZip") }
                        }
                    }
                    paramTypes("java.lang.String", "java.lang.String")
                    returnType("void")
                    modifiers(Modifier.STATIC)
                    usingNumbers(level)
                }
            }
        }
        put(point(AD_LOCATION_UTIL, "a", "double", "long", "double")) {
            matcher {
                declaredClass { usingStrings("commercial_info") }
                usingStrings("ad_location_longitude")
                paramTypes("double", "long", "double")
            }
        }
        put(point(AD_FEE_FILES, "b", "int")) {
            matcher {
                usingStrings("table_ad_report", "table_content_report")
                paramTypes("int")
                returnType("java.util.List")
            }
        }
        // The KMP report field writer: the one class with IReportExtraHandler's three `put` overloads over a JsonObjectBuilder.
        put(point("xo72", "put", "java.lang.String", "java.lang.String")) {
            matcher {
                declaredClass {
                    methods {
                        add { name("put"); paramTypes("java.lang.String", "java.lang.Object") }
                        add { name("put"); paramTypes("java.lang.String", "kotlin.jvm.functions.Function0") }
                    }
                    fields { add { type("kotlinx.serialization.json.JsonObjectBuilder") } }
                }
                name("put")
                paramTypes("java.lang.String", "java.lang.String")
                returnType("void")
            }
        }
        put(point(NEURONS, "reportExposure", "boolean", "java.lang.String", "java.util.Map", "java.util.List")) {
            matcher {
                declaredClass { usingStrings("infra.statistics.custom", "external_num1") }
                name("reportExposure")
                paramTypes("boolean", "java.lang.String", "java.util.Map", "java.util.List")
                modifiers(Modifier.STATIC)
            }
        }
        for (method in listOf("report", "trackT")) {
            val args = if (method == "report") arrayOf("boolean", "int", "java.lang.String", "java.util.Map")
                else arrayOf("boolean", "java.lang.String", "java.util.Map")
            put(point("com.bilibili.lib.push.BPushNeurons", method, *args)) {
                matcher {
                    declaredClass { methods { add { name("setNeuronsDelegate") } } }
                    name(method)
                    paramTypes(*args)
                    returnType("void")
                }
            }
        }
        for (level in listOf("d", "e", "i", "w")) {
            put(point("com.bilibili.lib.push.BPushLog", level, "java.lang.String", "java.lang.String")) {
                matcher {
                    declaredClass { usingStrings("PUSH_LG_") }
                    modifiers(Modifier.STATIC)
                    paramTypes("java.lang.String", "java.lang.String")
                    invokeMethods { add { name(level); paramTypes("java.lang.String", "java.lang.String") } }
                }
            }
        }
        put(STORED_EVENT_CTOR.id) {
            matcher {
                declaredClass { methods { add { name("getSnGenTime") } } }
                name("<init>")
                paramTypes("int", "java.lang.String", "java.lang.String", "java.util.Map", "long", "int", null, "java.util.Map", "int")
            }
        }
        for (owner in listOf("com.bilibili.lib.crashreport.CrashReporter", "com.bilibili.lib.blcrash.BLCrash")) {
            put(point(owner, "addExtra", "java.lang.String", "java.lang.String")) {
                matcher {
                    name("addExtra")
                    usingStrings("extra_")
                    declaredClass {
                        methods { add { name(if (owner.endsWith("BLCrash")) "getBizExt" else "putUserData") } }
                    }
                    paramTypes("java.lang.String", "java.lang.String")
                    returnType("void")
                }
            }
        }
        put(point("com.bilibili.base.ipc.IPCAppStateManager", "getActivityHistory", "android.content.Context")) {
            matcher {
                name("getActivityHistory")
                paramTypes("android.content.Context")
                returnType("java.lang.String")
            }
        }
        put(point("com.bilibili.lifeevent.LifeEventLog", "report", "java.lang.String", "java.util.Map")) {
            matcher {
                declaredClass { methods { add { name("setLogDelegate") } } }
                name("report")
                modifiers(Modifier.STATIC)
                paramTypes("java.lang.String", "java.util.Map")
                returnType("void")
            }
        }
        put(point("com.bilibili.lib.blcrash.b", "i", "java.util.Map")) {
            matcher {
                usingStrings("log_path", "feedback/android", ".gz")
                paramTypes("java.util.Map")
                modifiers(Modifier.STATIC)
                returnType("void")
            }
        }
        put(point("com.tencent.bugly.crashreport.CrashReport", "setUserId", "android.content.Context", "java.lang.String")) {
            matcher {
                usingStrings("userId should not be null")
                paramTypes("android.content.Context", "java.lang.String")
                modifiers(Modifier.STATIC)
            }
        }
        put(point("com.tencent.bugly.crashreport.crash.b", "a", "android.content.Context",
            "com.tencent.bugly.crashreport.crash.CrashDetailBean", "com.tencent.bugly.crashreport.common.info.a")) {
            matcher {
                usingStrings("libInfo %s")
                paramTypes("android.content.Context", "com.tencent.bugly.crashreport.crash.CrashDetailBean", null)
                modifiers(Modifier.STATIC)
            }
        }
        put(point("com.tencent.bugly.proguard.a", "a", "com.tencent.bugly.crashreport.biz.UserInfoBean")) {
            matcher {
                usingStrings("F06")
                paramTypes("com.tencent.bugly.crashreport.biz.UserInfoBean")
                modifiers(Modifier.STATIC)
            }
        }
        val eventArgs = arrayOf("java.lang.String", "java.lang.String", "int", "int", "java.util.Map", "java.util.Map", "com.bilibili.lib.neuron.core.model.BizModel")
        put(point("com.bilibili.lib.neuron.core.model.EventModel", "<init>", *eventArgs)) {
            matcher {
                name("<init>")
                declaredClass { methods { add { name("writeToParcel") } } }
                paramTypes("java.lang.String", "java.lang.String", "int", "int", "java.util.Map", "java.util.Map", null)
            }
        }
        put(point(KNEURON, "reportClick", "boolean", "java.lang.String", "java.util.Map", KNEURON_PAGE_TYPE)) {
            matcher {
                declaredClass { usingStrings("kmp.neuron.facade") }
                name("reportClick")
                paramTypes("boolean", "java.lang.String", "java.util.Map", null)
            }
        }
        put(point(KNEURON, "reportExposure", "boolean", "java.lang.String", "java.util.Map", "java.util.List", KNEURON_PAGE_TYPE)) {
            matcher {
                declaredClass { usingStrings("kmp.neuron.facade") }
                name("reportExposure")
                paramTypes("boolean", "java.lang.String", "java.util.Map", "java.util.List", null)
            }
        }
        put(KNEURON_PAGE_VIEW.id) {
            matcher {
                declaredClass { usingStrings("kmp.neuron.facade") }
                name("reportPageView")
                paramTypes("boolean", "java.lang.String", "java.lang.String", "int", "long", "java.util.Map", "long", "long", null)
            }
        }
        // The legacy MMA sender: the GET of one link, the only (String, boolean, callback) method with the fee senders' error text.
        put(point(LEGACY_MMA, "k", "java.lang.String", "boolean", "$LEGACY_MMA\$b")) {
            matcher {
                usingStrings("server error, code = ")
                paramTypes("java.lang.String", "boolean", null)
                returnType("void")
            }
        }
        // The KMP MMA uploader: of the report uploaders' `b`, the one that reads a report's url and ad_cb.
        put(point("lrh1", "b", "zr72", "boolean", "kotlin.jvm.functions.Function1", "kotlin.jvm.functions.Function0", "kotlin.jvm.functions.Function2", "kotlin.coroutines.jvm.internal.ContinuationImpl")) {
            matcher {
                usingStrings("url", "ad_cb")
                paramTypes(null, "boolean", "kotlin.jvm.functions.Function1", "kotlin.jvm.functions.Function0", "kotlin.jvm.functions.Function2", "kotlin.coroutines.jvm.internal.ContinuationImpl")
                returnType("java.lang.Object")
            }
        }
        put(point(GAME_MMA, "report", "com.bilibili.biligame.report.mma.MMARecord")) {
            matcher {
                usingStrings("__TRACKID__", "__EVENTID__")
                name("report")
                paramCount(1)
                modifiers(Modifier.STATIC)
            }
        }
        put(KMP_CARRIER.id) {
            matcher {
                declaredClass { usingStrings("persistedEncodedUaWeb") }
                modifiers(Modifier.STATIC)
                paramCount(0)
                returnType("java.lang.String")
                invokeMethods { add { name("getCarrierName"); paramCount(0) } }
            }
        }
        put(UI_REPORT_BODY.id) {
            matcher {
                declaredClass { usingStrings("AbsEventReport") }
                usingStrings("uploads")
                modifiers(Modifier.STATIC)
                paramTypes("java.util.List")
                returnType("java.lang.String")
            }
        }
        put(STORY_SHOWN_IDS.id) {
            matcher {
                declaredClass { methods { add { name("add"); paramTypes("int", "long") } } }
                name("getExposedIds")
                paramCount(0)
                returnType("java.lang.String")
            }
        }
        put(NEURON_LOGGER_INFO.id) {
            matcher {
                declaredClass {
                    fields { add { type("com.bilibili.gripper.api.log.GLog") } }
                    methods { add { name("i"); paramTypes("java.lang.String", "kotlin.jvm.functions.Function0") } }
                }
                paramTypes("java.lang.String", "java.lang.String")
                returnType("void")
                invokeMethods { add { name("i"); paramTypes("java.lang.String", "java.lang.String") } }
            }
        }
        // AdInfoUtil's identifier getters, in the class that logs the DNS client IP.
        for ((getter, params) in listOf("getAndroidId" to arrayOf("android.content.Context"), "getOaid" to emptyArray(), "getMacAddress" to arrayOf("android.content.Context"), "getDnsClientIp" to emptyArray(), "getNetworkOperatorName" to arrayOf("android.content.Context"))) {
            put(point(AD_INFO, getter, *params)) {
                matcher {
                    declaredClass { usingStrings("client-ip: ") }
                    name(getter)
                    paramTypes(*params)
                    returnType("java.lang.String")
                }
            }
        }
        for ((getter, sibling) in listOf("getBootMark" to "getUpdateMark", "getUpdateMark" to "getBootMark")) {
            put(point(AD_PLATFORM_SPEC, getter)) {
                matcher {
                    declaredClass { methods { add { name(sibling) } } }
                    name(getter)
                    paramCount(0)
                    returnType("java.lang.String")
                }
            }
        }
        // The KMP ad stack's start, which copies the device's identifiers and falls back to the empty MAC.
        put(point(KMP_PLATFORM_SPEC, "h", "kntr.app.ad.base.protocol.platformspec.IAdPlatformSpecProvider")) {
            matcher {
                declaredClass { usingStrings("persistedEncodedUaWeb") }
                usingStrings("02:00:00:00:00:00")
                paramCount(1)
                returnType("void")
                modifiers(Modifier.STATIC)
            }
        }
        put(STARTUP_APP_LIST_PROBE.id) {
            matcher {
                declaredClass { usingStrings("app_coexist_time") }
                name("isTodayFirstAppCoexist")
                paramCount(0)
                returnType("boolean")
            }
        }
        put(INSTALLED_APPS.id) {
            matcher {
                declaredClass { usingStrings("Get installed apps.") }
                name("getInstalledApps")
                paramCount(0)
                returnType("java.util.List")
            }
        }
        put(FINGERPRINT_UPLOAD.id) {
            matcher {
                name("run")
                usingStrings("biliid.httpposter", "Retry with retry=%d.")
                paramCount(0)
            }
        }
        put(RISK_COLLECT.id) {
            matcher {
                usingStrings("dt1", "dt2", "collect_api")
                paramTypes("java.lang.String", "boolean", "java.lang.String", "java.lang.String", null)
                returnType("java.lang.Object")
            }
        }
        put(FINGERPRINT_DATA.id) {
            matcher {
                declaredClass { usingStrings("Data(main=", ", propery=") }
                name("<init>")
                paramTypes("java.util.Map", "java.util.Map", "java.util.Map")
            }
        }
        put(DEVICE_META.id) {
            matcher {
                usingStrings("wifimaclist", "app_install_time", "user_agent")
                paramTypes("android.content.Context")
                returnType("java.util.Map")
            }
        }
        put(KMP_DEVICE_META.id) {
            matcher {
                usingStrings("wifimaclist", "app_install_time", "user_agent")
                paramCount(0)
                returnType("java.util.Map")
            }
        }
        put(SHUMENG_SWITCH.id) {
            matcher {
                name("<init>")
                paramCount(1)
                callerMethods { add { name("provideFingerprint2Feature") } }
            }
        }
        put(DEVICE_INFO_REPORT.id) {
            matcher {
                declaredClass { usingStrings("sp_umeng_report_device_info_success") }
                modifiers(Modifier.STATIC)
                paramCount(0)
                returnType("void")
                invokeMethods { add { name("launch\$default") } }
            }
        }
        put(INSTALLED_APP_BITS.id) {
            matcher {
                paramTypes("android.content.Context", "java.lang.String")
                returnType("java.lang.String")
                invokeMethods {
                    add { name("checkAppInstalled") }
                    add { name("parseArray") }
                    add { name("bitCount") }
                }
            }
        }
        for ((target, params) in listOf(
            KMP_EVENT_CTOR to arrayOf("int", "int", "java.lang.String", "java.lang.String", "java.util.Map"),
            KMP_STORED_EVENT_CTOR to arrayOf("int", "java.lang.String", "java.lang.String", "java.util.Map", "long", "int", null, "int", "java.util.Map"),
        )) {
            put(target.id) {
                matcher {
                    declaredClass { usingStrings("NeuronEvent{mSn=") }
                    name("<init>")
                    paramTypes(*params)
                }
            }
        }
        put(KMP_PUBLIC_FIELDS.id) {
            matcher {
                usingStrings("public extend fields provider threw; falling back to empty map")
                paramCount(0)
                returnType("java.util.Map")
            }
        }
        put(PLAY_REPORT.id) {
            matcher {
                modifiers(Modifier.STATIC)
                usingStrings("oaid", "polaris_action_id", "access_key", "mobi_app")
                paramCount(0)
                returnType("java.util.Map")
            }
        }
        put(HEARTBEAT_CTOR.id) {
            matcher {
                name("<init>")
                usingStrings("oaid", "miniplayer_play_time", "list_play_time")
            }
        }
        put(NEURON_PUBLIC_FIELDS.id) {
            matcher {
                name("publicExtendFiled")
                paramCount(0)
                returnType("java.util.Map")
            }
        }
        put(NEURON_EVENT_FIELDS.id) {
            matcher {
                declaredClass { methods { add { name("getSnGenTime") } } }
                modifiers(Modifier.STATIC)
                paramTypes("java.util.Map")
                returnType("java.util.Map")
            }
        }
        put(APP_LIST_UPLOAD.id) {
            matcher {
                name("executeExClimbAppleTrees")
                paramCount(1)
            }
        }
        put(ADD_HEADER.id) {
            matcher {
                // Tencent's bundled copy of okhttp has no per-request call timeout.
                declaredClass { methods { add { name("cacheControl") }; add { name("callTimeout") } } }
                name("addHeader")
                paramTypes("java.lang.String", "java.lang.String")
            }
        }
        put(point(APP_LIST_HELPER, "install","android.content.Context", "com.bilibili.lib.dd.GDeviceDecision", "boolean")) {
            matcher {
                usingStrings("ff_ad_use_online_applist")
                paramTypes("android.content.Context", null, "boolean")
                returnType("void")
            }
        }
        put(point(APP_LIST_HELPER, "getRealTimeProbe")) {
            matcher {
                usingStrings("real-time probes: ")
                paramCount(0)
                returnType("java.lang.String")
            }
        }
        put(point(AD_LOCATION_UTIL, "getCacheLocation")) {
            matcher {
                declaredClass { usingStrings("commercial_info") }
                usingStrings("location_mode", "ad_location_time")
                paramCount(0)
            }
        }
        put(point(AD_LOCATION_UTIL, "requestJitLocation\$srcs_legacy_andruid_biz_biliad_comm_comm_base")) {
            matcher {
                declaredClass { usingStrings("commercial_info") }
                usingStrings("location_mode")
                paramCount(0)
                returnType("void")
            }
        }
        put(point(LOCALIZATION_NUMBER_FORMAT, "a", LOCALIZATION_NUMBER_FORMAT_RULE, "long", "int", "boolean")) {
            matcher {
                paramTypes(null, "long", "int", "boolean")
                returnType("java.lang.String")
                modifiers(Modifier.STATIC)
                // Since 9.23 the config strings live in a separate rule loader. Match the formatter itself.
                invokeMethods {
                    add {
                        declaredClass("java.lang.Math")
                        name("abs")
                        paramTypes("long")
                    }
                    add {
                        declaredClass("java.lang.Math")
                        name("pow")
                        paramTypes("double", "double")
                    }
                    add {
                        declaredClass("kotlin.text.StringsKt")
                        name("padStart")
                        paramTypes("java.lang.String", "int", "char")
                    }
                    add {
                        declaredClass("kotlin.text.StringsKt")
                        name("trimEnd")
                        paramTypes("java.lang.String", "char[]")
                    }
                }
            }
        }
        put(point(LEGACY_NUMBER_FORMAT, "format", "long", "java.lang.String")) {
            matcher {
                declaredClass { usingStrings("一万名外", "%d时%d分%d秒") }
                usingNumbers(99999500, 100000000)
                paramTypes("long", "java.lang.String")
                returnType("java.lang.String")
                modifiers(Modifier.STATIC)
            }
        }
        put(BILI_CALL_EXECUTE.id) {
            matcher {
                paramCount(0)
                returnType("retrofit2.Response")
                usingStrings("local api restriction")
            }
        }
    }

    private const val UPDATE_HELPER = "tv.danmaku.bili.update.api.UpdateHelper"
    private const val MAIN_DIALOG_MANAGER = "com.bilibili.app.dialogmanager.MainDialogManager"
    private const val MAIN_RESOURCE_MANAGER = "tv.danmaku.bili.ui.main2.resource.MainResourceManager"
    private const val SPLASH_SELECT = "tv.danmaku.bili.splash.ad.core.SplashOrderSelectComponentKt"
    private const val SPLASH_MODEL = "tv.danmaku.bili.splash.ad.model"
    private const val PEGASUS_RESPONSE = "com.bilibili.pegasus.data.base.PegasusResponse"
    private const val PAUSED_PAGE_API = "kntr.app.ad.biz.videodetail.pausedpage.b"
    private const val SEEK_WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
    private const val FUNCTION_WIDGET = "tv.danmaku.biliplayerv2.widget.AbsFunctionWidget"
    private const val PLAYER_CONTAINER = "tv.danmaku.biliplayerv2.PlayerContainer"
    private const val IJK_P2P = "tv.danmaku.ijk.media.player.P2P"
    private const val LIB_BILI_PACKAGE = "com.bilibili.nativelibrary"
    private const val LIB_BILI = "$LIB_BILI_PACKAGE.LibBili"
    private const val LIVE_P2P_TYPE ="com.bilibili.bililive.playercore.p2p.P2PType"
    private const val NEURONS = "com.bilibili.lib.neuron.api.Neurons"
    private const val APP_LIST_HELPER = "com.bilibili.ad.comm.applist.AppListHelper"
    private const val AD_LOCATION_UTIL = "com.bilibili.ad.comm.utils.LocationUtil"
    private const val AD_FEE_FILES = "com.bilibili.ad.core.report.fee_mma.FilePersistence"
    private const val DRAW_SCOPE = "androidx.compose.ui.graphics.drawscope.DrawScope"
    private const val BLOG = "tv.danmaku.android.log.BLog"
    private const val KNEURON = "kntr.base.neuron.KNeuron"
    private const val KNEURON_PAGE_TYPE = "kntr.base.neuron.IPlatformNeuron\$PageType"
    private const val LEGACY_MMA = "com.bilibili.ad.core.report.fee_mma.f"
    private const val GAME_MMA = "com.bilibili.biligame.report.mma.MMAReportProcess"
    private const val AD_INFO = "com.bilibili.adcommon.utils.AdInfoUtil"
    private const val AD_PLATFORM_SPEC = "com.bilibili.ad.comm.utils.PlatformSpec"
    private const val KMP_PLATFORM_SPEC = "kntr.app.ad.common.platformspec.AdPlatformSpec"
    private const val LOCALIZATION_NUMBER_FORMAT = "kntr.base.localization.g"
    private const val LOCALIZATION_NUMBER_FORMAT_RULE = "kntr.base.localization.h"
    private const val LEGACY_NUMBER_FORMAT = "com.bilibili.base.util.NumberFormat"

    private fun point(className: String, name: String, vararg params: String) = MethodRef(className, name, params.toList()).id

    /**
     * A Kotlin data class's `getX()`, which the app calls, as opposed to its `componentN()`, which has the same body and
     * no caller.
     */
    private fun FindMethod.splashGetter(toStringPrefix: String, serialName: String) {
        matcher {
            declaredClass { usingStrings(toStringPrefix) }
            paramCount(0)
            returnType("java.util.List")
            usingFields {
                add {
                    field {
                        annotations {
                            add {
                                type("com.google.gson.annotations.SerializedName")
                                addElement { name("value"); stringValue(serialName) }
                            }
                        }
                    }
                    usingType(UsingType.Read)
                }
            }
            callerMethods { add(MethodMatcher()) }
        }
    }

    /** The scope is the second parameter, or the last one since 9.26, where another class draws with the same parameters. */
    private fun MethodMatcher.flatTrack() {
        declaredClass { methods { add { roundTrack() } } }
        modifiers(Modifier.STATIC)
        paramTypes("float", null, "float", "float", "float", null, null)
        returnType("void")
    }

    private fun MethodMatcher.roundTrack() {
        modifiers(Modifier.STATIC)
        paramTypes("float", "float", "float", DRAW_SCOPE, "float", "float", "float", "float", "float", "long")
        returnType("void")
    }

    /** The one check of a video's end screen, in the class using [strings], that asks for the countdown experiment. */
    private fun MethodMatcher.endCountdown(vararg strings: String) {
        declaredClass { usingStrings(*strings) }
        paramCount(0)
        returnType("boolean")
        invokeMethods { add { name("getUsesEndPageCountdown") } }
    }

    /** The two items Bilibili adds to the 更多 panel by itself. */
    private fun MethodMatcher.localMenuItems() {
        usingStrings("local-subtitle-settings", "local-offline-subtitle-switch")
    }

    private fun MethodMatcher.androidPressSpeed() {
        usingStrings("united_player_archive_info", "script_pace")
        paramCount(1)
        returnType("float")
    }

    private fun MethodMatcher.kmpPressSpeed() {
        paramTypes(null, "java.lang.Float")
        returnType("float")
        invokeMethods { add { name("getScriptPace") } }
    }

    private fun FindMethod.speedGroup(reader: MethodMatcher.() -> Unit) {
        matcher {
            declaredClass {
                usingStrings("LongPressSpeedConfig(group=")
                fields { add { readMethods { add(reader) } } }
            }
            name("<init>")
            paramCount(1)
        }
    }

    private fun ClassMatcher.mossNetworkMetadata() {
        modifiers(Modifier.FINAL)
        methods {
            add { name("getCarrierOid") }
            add { name("getTfType") }
        }
    }

    private fun FindMethod.overrideOf(name: String, declaredClass: ClassMatcher.() -> Unit, vararg params: String) {
        matcher {
            declaredClass(declaredClass)
            name(name)
            paramTypes(*params)
        }
    }
}
