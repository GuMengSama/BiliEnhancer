package io.github.bilienhancer.app

import io.github.bilienhancer.core.AdapterKind
import io.github.bilienhancer.core.MethodRef
import io.github.bilienhancer.core.SettingsPoints
import io.github.bilienhancer.core.SettingsPoints.PHONE_FRAGMENT
import io.github.bilienhancer.core.SettingsPoints.WIDE_FRAGMENT
import java.lang.reflect.Modifier
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher

typealias Fingerprint = FindMethod.() -> Unit

object Fingerprints {
    val all: Map<String, Fingerprint> = buildMap {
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
        val phoneClass: ClassMatcher.() -> Unit = { usingStrings("bilibili://preference/dark-mode", "main.setting.sleep-reminder.0.click") }
        // The two pages share their strings. The tablet page is a Kotlin class and so final, the phone page is not.
        val wideClass: ClassMatcher.() -> Unit = {
            usingStrings("ff_side_center_setting_entrance_visibility", "permission_url.base_function_privacy")
            modifiers(Modifier.FINAL)
        }
        put(SettingsPoints.create(PHONE_FRAGMENT).id) { overrideOf("onCreatePreferences", phoneClass, "android.os.Bundle", "java.lang.String") }
        put(SettingsPoints.click(PHONE_FRAGMENT).id) { overrideOf("onPreferenceTreeClick", phoneClass, "androidx.preference.Preference") }
        put(SettingsPoints.create(WIDE_FRAGMENT).id) { overrideOf("onCreatePreferences", wideClass, "android.os.Bundle", "java.lang.String") }
        put(SettingsPoints.click(WIDE_FRAGMENT).id) { overrideOf("onPreferenceTreeClick", wideClass, "androidx.preference.Preference") }
        put(SettingsPoints.MAIN_FRAME_VIEW_CREATED.id) {
            overrideOf(
                "onViewCreated",
                { usingStrings("syncToolBarAvatar, from = ", "tryReportDefaultSearchWordShow, error, home page not visible") },
                "android.view.View",
                "android.os.Bundle",
            )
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

    private fun FindMethod.overrideOf(name: String, declaredClass: ClassMatcher.() -> Unit, vararg params: String) {
        matcher {
            declaredClass(declaredClass)
            name(name)
            paramTypes(*params)
        }
    }
}
