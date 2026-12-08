package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.v2ray.ang.R

/** The three bottom tabs of the main screen. */
enum class MainTab(@DrawableRes val iconRes: Int, @StringRes val labelRes: Int) {
    Home(R.drawable.ic_home_24dp, R.string.tab_home),
    Configs(R.drawable.ic_file_24dp, R.string.tab_configs),
    Settings(R.drawable.ic_settings_24dp, R.string.title_settings)
}
