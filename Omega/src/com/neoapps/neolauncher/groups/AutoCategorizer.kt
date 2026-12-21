/*
 * This file is part of Neo Launcher
 * Copyright (c) 2026   Neo Launcher Team
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */

package com.neoapps.neolauncher.groups

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import com.android.launcher3.R
import com.android.launcher3.pm.UserCache
import com.android.launcher3.util.ComponentKey
import com.neoapps.neolauncher.groups.category.DrawerTabs
import com.neoapps.neolauncher.groups.category.FlowerpotTabs
import com.neoapps.neolauncher.preferences.NeoPrefs

/**
 * tw3: local, offline auto-categorization of drawer apps into custom tabs.
 *
 * Classification priority (highest first):
 *  0. fixed package overrides (e.g. Play Store -> settings/shopping ambiguity)
 *  1. keyword rules on package name + label (ASCII keywords match whole tokens only)
 *  2. intent / component traits (browser, dialer, camera, IME, VPN)
 *  3. Android [ApplicationInfo.category]
 *
 * Existing manual assignments are never changed: only apps that are not in any custom tab
 * and not matched by any flowerpot tab are considered.
 */
object AutoCategorizer {

    enum class Cat(val titleRes: Int, val synonyms: List<String>) {
        COMMUNICATION(R.string.auto_cat_communication, listOf("通訊", "社群", "社交", "communication", "social", "chat")),
        GAME(R.string.auto_cat_game, listOf("遊戲", "游戏", "game", "games", "gaming")),
        MEDIA(R.string.auto_cat_media, listOf("影音", "媒體", "媒体", "娛樂", "娱乐", "音樂", "影片", "media", "entertainment", "video", "music")),
        NAVIGATION(R.string.auto_cat_navigation, listOf("導航", "导航", "旅遊", "旅游", "交通", "地圖", "navigation", "travel", "maps")),
        READING(R.string.auto_cat_reading, listOf("閱讀", "阅读", "新聞", "新闻", "書籍", "reading", "news", "books")),
        FINANCE(R.string.auto_cat_finance, listOf("金融", "財務", "财务", "銀行", "支付", "finance", "banking")),
        SHOPPING(R.string.auto_cat_shopping, listOf("購物", "购物", "shopping")),
        SETTINGS(R.string.auto_cat_settings, listOf("設定", "设置", "系統", "系统", "settings", "system")),
        TOOLS(R.string.auto_cat_tools, listOf("工具", "效率", "實用", "实用", "辦公", "办公", "tools", "productivity", "utilities")),
        BROWSER(R.string.auto_cat_browser, listOf("瀏覽器", "浏览器", "browser", "browsers")),
        HEALTH(R.string.auto_cat_health, listOf("健康", "運動", "运动", "health", "fitness")),
    }

    /** Titles of an existing "internet" tab that browsers are filed into before falling back to tools. */
    private val networkTabSynonyms = listOf("網路", "网络", "internet", "web", "online", "network")

    private class Rule(val cat: Cat, keywords: List<String>) {
        // ASCII keywords match whole tokens of the package name / label (split on non-letters),
        // so short words like "ai", "bus", "pay" don't match inside unrelated words.
        val ascii: Set<String> = keywords.filter { k -> k.all { it.code < 128 } }
            .map { it.lowercase().filter { c -> c.isLetterOrDigit() } }.filter { it.isNotEmpty() }.toSet()
        val cjk: List<String> = keywords.filter { k -> k.any { it.code >= 128 } }
    }

    private fun rule(cat: Cat, vararg kw: String) = Rule(cat, kw.toList())

    // Order matters: earlier rules win (e.g. finance "linepay" before communication "line").
    // tw3 review: removed overly broad tokens ("sec", "map", "feed", "store", "card", "speed",
    // "player", "keep", "drive", "cloud", "edge", "mio", "ai", "3c") that mis-filed unrelated apps.
    private val rules = listOf(
        rule(Cat.FINANCE, "bank", "banking", "pay", "payment", "wallet", "ctbc", "cathay", "taishin",
            "esun", "fubon", "richart", "linepay", "jkopay", "pxpay", "icash", "easycard", "stock",
            "securities", "銀行", "中信", "中國信託", "支付", "錢包", "金融", "證券", "股票", "悠遊卡"),
        rule(Cat.SHOPPING, "shopee", "momo", "pchome", "ruten", "coupang", "amazon", "taobao", "pxmart",
            "foodpanda", "ubereats", "shop", "shopping", "購物", "蝦皮", "全聯", "商城", "外送"),
        rule(Cat.GAME, "game", "games", "unity", "unreal", "minecraft", "genshin", "遊戲"),
        rule(Cat.COMMUNICATION, "line", "telegram", "whatsapp", "messenger", "wechat", "discord", "slack",
            "teams", "threads", "instagram", "facebook", "twitter", "x.com", "mail", "gmail", "outlook",
            "phone", "dialer", "contacts", "sms", "mms", "通訊", "訊息", "電話", "聯絡人", "郵件"),
        rule(Cat.READING, "legado", "legato", "kindle", "readmoo", "kobo", "zhihu", "reddit", "medium", "rss",
            "reader", "book", "books", "comic", "manga", "閱讀", "知乎", "漫畫", "小說", "新聞"),
        rule(Cat.NAVIGATION, "maps", "waze", "gps", "navi", "navigation", "uber", "taxi", "bus",
            "mrt", "railway", "thsr", "flight", "hotel", "地圖", "導航", "神速", "公車", "捷運", "台鐵", "高鐵"),
        rule(Cat.HEALTH, "health", "fitness", "wearable", "zepp", "garmin", "strava", "運動", "健康", "手環", "醫療"),
        rule(Cat.MEDIA, "youtube", "netflix", "disney", "spotify", "music", "video", "gallery",
            "photos", "camera", "tiktok", "bilibili", "twitch", "podcast", "相簿", "相機", "音樂", "影片",
            "影音", "電視", "影視"),
        rule(Cat.SETTINGS, "settings", "setting", "securitycenter", "updater", "permission", "backup",
            "launcher", "設定", "安全中心", "系統更新"),
        rule(Cat.BROWSER, "browser", "chrome", "firefox", "quetta", "opera", "vivaldi", "brave", "emmx",
            "瀏覽器"),
        rule(Cat.TOOLS, "termux", "xplore", "explorer", "files", "file", "kernelsu", "magisk", "lsposed",
            "shizuku", "adb", "ssh", "vpn", "tailscale", "clash", "v2ray", "adguard", "calc", "calculator",
            "clock", "deskclock", "calendar", "notes", "authenticator", "1password", "bitwarden", "gemini",
            "grok", "chatgpt", "claude", "battery", "cpu", "工具", "檔案",
            "計算機", "時鐘", "日曆", "筆記", "電池", "雲端"),
    )

    /** Packages whose names/labels would otherwise be misleading. Checked before keyword rules. */
    private val packageOverrides = mapOf(
        "com.android.vending" to Cat.SETTINGS, // Play 商店 / Play Store: system app, not a shopping app
    )

    // Tokens that must not trigger a rule on their own (vendor prefixes etc.)
    private val ignoredTokens = setOf("android", "google", "com", "apps", "app")

    class Plan(
        val assignments: Map<DrawerTabs.CustomTab, List<ComponentKey>>,
        val newTabs: Map<Cat, List<ComponentKey>>,
    ) {
        val appCount: Int get() = assignments.values.sumOf { it.size } + newTabs.values.sumOf { it.size }
        val newTabCount: Int get() = newTabs.size
    }

    private data class AppEntry(val key: ComponentKey, val pkg: String, val label: String)

    /** The drawer tab model that is actually shown (tabs or flowerpot categorization share it). */
    private fun tabsModel(): DrawerTabs = NeoPrefs.getInstance().drawerTabs

    /** Must be called off the main thread. */
    fun computePlan(context: Context, createMissing: Boolean): Plan {
        val tabsModel = tabsModel()
        val allTabs = tabsModel.groups
        val customTabs = allTabs.filterIsInstance<DrawerTabs.CustomTab>()
        val flowerpotTabs = allTabs.filterIsInstance<FlowerpotTabs.FlowerpotTab>()

        // Apps already placed in a custom tab, or collected by a flowerpot tab, are left alone.
        val categorized = HashSet<ComponentKey>()
        customTabs.forEach { categorized.addAll(it.contents.value()) }
        val flowerpotCovered = HashSet<ComponentKey>()
        flowerpotTabs.forEach { tab ->
            try {
                flowerpotCovered.addAll(tab.getMatches())
            } catch (_: Throwable) {
                // unreadable flowerpot: ignore, worst case the app is offered for categorization
            }
        }
        categorized.addAll(flowerpotCovered)
        // flowerpot matches are per activity; treat the whole package as covered by the pot
        val flowerpotPackages = flowerpotCovered.mapTo(HashSet()) { it.componentName.packageName to it.user }

        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val apps = ArrayList<AppEntry>()
        UserCache.INSTANCE.get(context).userProfiles.forEach { user ->
            launcherApps.getActivityList(null, user).forEach { lai ->
                val key = ComponentKey(lai.componentName, lai.user)
                if (key !in categorized && (lai.componentName.packageName to lai.user) !in flowerpotPackages) {
                    apps.add(AppEntry(key, lai.componentName.packageName, lai.label?.toString() ?: ""))
                }
            }
        }

        val pm = context.packageManager
        val traits = queryTraits(pm)
        val decided = LinkedHashMap<AppEntry, Cat>()
        apps.distinctBy { it.key }.forEach { app ->
            classify(pm, app, traits)?.let { decided[app] = it }
        }

        // Map categories to existing custom tabs by title synonyms
        val tabFor = HashMap<Cat, DrawerTabs.CustomTab>()
        Cat.entries.forEach { cat ->
            customTabs.firstOrNull { tab -> matchesTitle(tab.title, cat.synonyms) }?.let { tabFor[cat] = it }
        }
        // Browsers: existing browser tab -> existing "網路" tab -> existing tools tab
        if (Cat.BROWSER !in tabFor) {
            (customTabs.firstOrNull { matchesTitle(it.title, networkTabSynonyms) } ?: tabFor[Cat.TOOLS])
                ?.let { tabFor[Cat.BROWSER] = it }
        }
        // Media: if a flowerpot tab (e.g. "媒體") already covers media, never create a new "影音" tab
        val mediaCoveredByFlowerpot = Cat.MEDIA !in tabFor &&
                flowerpotTabs.any { matchesTitle(it.title, Cat.MEDIA.synonyms) || isMediaPot(it) }

        val assignments = LinkedHashMap<DrawerTabs.CustomTab, MutableList<ComponentKey>>()
        val newTabs = LinkedHashMap<Cat, MutableList<ComponentKey>>()
        decided.forEach { (app, cat) ->
            val tab = tabFor[cat]
            if (tab != null) {
                assignments.getOrPut(tab) { ArrayList() }.add(app.key)
            } else if (createMissing && !(cat == Cat.MEDIA && mediaCoveredByFlowerpot)) {
                newTabs.getOrPut(cat) { ArrayList() }.add(app.key)
            }
        }
        return Plan(assignments, newTabs)
    }

    private fun isMediaPot(tab: FlowerpotTabs.FlowerpotTab): Boolean {
        val pot = try {
            tab.potName.value()
        } catch (_: Throwable) {
            null
        }
        return pot != null && pot.uppercase() in setOf("ENTERTAINMENT", "MUSIC", "VIDEO", "PHOTOGRAPHY")
    }

    /** Apply a plan on the main thread (model objects are owned by the UI thread). */
    fun applyPlan(context: Context, plan: Plan): Int {
        val prefs = NeoPrefs.getInstance()
        val tabsModel = prefs.drawerTabs
        var count = 0
        plan.assignments.forEach { (tab, keys) ->
            if (tab in tabsModel.groups) {
                val items = HashSet(tab.contents.value())
                keys.forEach { if (items.add(it)) count++ }
                tab.contents.value = items
            }
        }
        plan.newTabs.forEach { (cat, keys) ->
            if (keys.isNotEmpty()) {
                val tab = DrawerTabs.CustomTab(context)
                tab.title = context.getString(cat.titleRes)
                tab.contents.value = HashSet(keys)
                tab.hideFromAllApps.value = true
                tabsModel.addGroup(tab)
                count += keys.size
            }
        }
        if (count > 0) {
            tabsModel.saveToJson()
            prefs.reloadTabs()
        }
        return count
    }

    private fun matchesTitle(title: String, synonyms: List<String>): Boolean {
        val t = title.trim().lowercase().replace(" ", "")
        if (t.isEmpty()) return false
        return synonyms.any { syn ->
            val s = syn.lowercase()
            if (s.all { it.code < 128 }) t == s || t.split(Regex("[^a-z0-9]+")).contains(s)
            else t.contains(s)
        }
    }

    private class Traits(
        val browsers: Set<String>,
        val dialers: Set<String>,
        val cameras: Set<String>,
        val imes: Set<String>,
        val vpns: Set<String>,
    )

    private fun queryTraits(pm: PackageManager): Traits {
        fun pkgs(intent: Intent): Set<String> = try {
            pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                .mapNotNullTo(HashSet()) { it.activityInfo?.packageName }
        } catch (_: Exception) {
            emptySet()
        }

        fun services(action: String): Set<String> = try {
            pm.queryIntentServices(Intent(action), PackageManager.MATCH_ALL)
                .mapNotNullTo(HashSet()) { it.serviceInfo?.packageName }
        } catch (_: Exception) {
            emptySet()
        }

        // Only apps that declare themselves as browsers (CATEGORY_APP_BROWSER). Querying every
        // activity that handles https:// links would match most apps with deep links.
        val browsers = pkgs(Intent(Intent.ACTION_MAIN).addCategory(CATEGORY_APP_BROWSER))
        val dialers = pkgs(Intent(Intent.ACTION_DIAL)) +
                pkgs(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:"))) +
                pkgs(Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:")))
        val cameras = pkgs(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)) +
                pkgs(Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE))
        return Traits(
            browsers = browsers,
            dialers = dialers,
            cameras = cameras,
            imes = services("android.view.InputMethod"),
            vpns = services("android.net.VpnService"),
        )
    }

    private const val CATEGORY_APP_BROWSER = "android.intent.category.APP_BROWSER"

    private val settingsPackages = setOf(
        "com.android.settings", "com.miui.securitycenter", "com.xiaomi.misettings",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
    )

    private fun classify(pm: PackageManager, app: AppEntry, traits: Traits): Cat? {
        val pkg = app.pkg
        packageOverrides[pkg]?.let { return it }

        // keywords
        keywordMatch(pkg, app.label)?.let { return it }

        // intent / component traits
        if (pkg in settingsPackages || pkg.startsWith("com.android.settings")) return Cat.SETTINGS
        if (pkg in traits.browsers) return Cat.BROWSER
        if (pkg in traits.imes || pkg in traits.vpns) return Cat.TOOLS
        if (pkg in traits.dialers) return Cat.COMMUNICATION
        if (pkg in traits.cameras) return Cat.MEDIA

        val category = try {
            pm.getApplicationInfo(pkg, 0).category
        } catch (_: Exception) {
            ApplicationInfo.CATEGORY_UNDEFINED
        }
        // declared category
        return when (category) {
            ApplicationInfo.CATEGORY_SOCIAL -> Cat.COMMUNICATION
            ApplicationInfo.CATEGORY_GAME -> Cat.GAME
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_IMAGE -> Cat.MEDIA
            ApplicationInfo.CATEGORY_MAPS -> Cat.NAVIGATION
            ApplicationInfo.CATEGORY_NEWS -> Cat.READING
            ApplicationInfo.CATEGORY_PRODUCTIVITY -> Cat.TOOLS
            ApplicationInfo.CATEGORY_ACCESSIBILITY -> Cat.SETTINGS
            else -> null
        }
    }

    private fun keywordMatch(pkg: String, label: String): Cat? {
        val tokens = HashSet<String>()
        pkg.lowercase().split(Regex("[^a-z0-9]+")).forEach { if (it !in ignoredTokens) tokens.add(it) }
        label.lowercase().split(Regex("[^a-z0-9]+")).forEach { if (it.isNotEmpty()) tokens.add(it) }
        // joined forms for multi-part keywords like "x.com" / "ubereats" / "linepay"
        val joinedPkg = pkg.lowercase().filter { it.isLetterOrDigit() }
        val joinedLabel = label.lowercase().filter { it.isLetterOrDigit() }
        val text = (pkg + " " + label).lowercase()
        for (r in rules) {
            if (r.ascii.any { it in tokens || (it.length >= 6 && (it in joinedPkg || it in joinedLabel)) }) return r.cat
            if (r.cjk.any { it in text }) return r.cat
        }
        return null
    }
}
