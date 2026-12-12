package io.github.bilienhancer.hook

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import io.github.bilienhancer.core.Contract
import io.github.bilienhancer.core.SettingsPoints

@SuppressLint("DiscouragedApi")
internal fun Resources?.hostResourceId(name: String, type: String, packageName: String?): Int =
    this?.getIdentifier(name, type, packageName?.takeIf { it.isNotEmpty() } ?: Contract.HOST_PACKAGE) ?: 0

internal fun Context.mineEntryIconId(): Int = resources.hostResourceId(SettingsPoints.MINE_ENTRY_ICON_RES, "drawable", packageName)
