package com.nuvio.tv.domain.model

/** A theme to pick: a built-in one ([AppSkin]), or one someone made (`MyTheme`). */
interface ThemeChoice {
    /** What it is saved as. */
    val key: String
}

/** A theme: how menus, buttons and panels are drawn. The colour theme ([AppTheme]) is picked separately. */
enum class AppSkin : ThemeChoice {
    CLASSIC,
    GLASS,
    MATERIAL;

    override val key get() = name

    companion object {
        /** The theme saved as [name]; Classic for none, or one this version doesn't have. */
        fun of(name: String?): AppSkin = entries.firstOrNull { it.name == name } ?: CLASSIC
    }
}
