package app.webrpi.shell

/**
 * Every string the shell shows, in both languages.
 *
 * The language is a setting inside the app, chosen on the settings sheet, not
 * the system language: it is stored with the same key and values the page
 * uses (`rpi-web-language`), so the toolbar and the page always agree.
 * Android string resources cannot do this, they follow the system locale.
 */
object Strings {
    const val KEY_LANGUAGE = "rpi-web-language"

    fun language(code: String?): String = if (code == "en") "en" else "zh"

    private val zh = mapOf(
        "app_name" to "WebrPi",
        "site_switch" to "切换站点",
        "site_add" to "添加站点",
        "site_manage" to "管理站点",
        "site_rename" to "重命名",
        "site_remove" to "移除",
        "site_current" to "当前站点",
        "settings" to "设置",
        "language" to "语言",
        "language_zh" to "中文",
        "language_en" to "English",
        "sites" to "站点",
        "refresh" to "刷新",
        "back" to "返回",
        "status_online" to "已连接",
        "status_checking" to "连接中",
        "status_offline" to "无法连接",
        "cancel" to "取消",
        "save" to "保存",
        "done" to "完成",
        "remove" to "移除",
        "site_add_title" to "添加站点",
        "site_add_hint" to "https://example.com",
        "site_add_exists" to "该站点已在列表中",
        "site_add_invalid" to "请输入 HTTPS 站点地址",
        "site_add_full" to "站点数量已达上限",
        "site_add_saved" to "已添加",
        "site_none" to "未添加站点",
        "crash_title" to "内部错误",
        "crash_copy" to "复制",
        "crash_copied" to "已复制，请发给我",
        "site_none_text" to "添加一个地址开始使用。站点由你添加，随时可以移除。",
        "site_rename_title" to "重命名站点",
        "site_rename_hint" to "站点名称",
        "site_rename_empty" to "留空则显示地址",
        "site_name_too_long" to "名称最多 %d 个字符",
        "site_remove_title" to "移除站点？",
        "site_remove_text" to "将从列表移除「%s」。不会断开当前连接，也不会删除远端会话。",
        "site_switch_title" to "切换到「%s」？",
        "site_switch_text" to "将离开当前页面，未发送的草稿会丢失。正在运行的任务不受影响。",
        "action_switch" to "切换",
        "storage_error" to "保存失败，请重试",
        "no_browser" to "未找到浏览器",
        "open_external_title" to "在浏览器中打开？",
        "open_external_text" to "目标地址：%s\n不会把登录凭据传给浏览器。",
        "open_external_plain" to "注意：HTTP 链接未加密。",
        "open_external" to "打开",
        "unsupported_link" to "仅支持在系统浏览器中打开 HTTP/HTTPS 网页。",
        "error_blocked" to "已阻止跳转到其他站点。",
        "error_load" to "页面加载失败（%d）",
        "error_http" to "站点暂不可用（HTTP %d）",
        "error_tls" to "站点证书校验失败，已停止连接。",
        "error_hint" to "请检查网络后重试，或切换站点。",
        "error_with_hint" to "%s\n%s",
        "no_picker" to "未找到系统文件选择器。",
        "site_saved_fail" to "站点保存失败，未切换。",
        "watch_title" to "正在监听会话",
        "watch_fresh" to "刚刚检查过 · 有会话完成、中断或等待处理时会通知你",
        "watch_late" to "已 %s 没能检查，系统可能正在限制后台运行 · 有会话完成、中断或等待处理时会通知你",
        "watch_waiting" to "正在连接节点 · 有会话完成、中断或等待处理时会通知你",
        "watch_under_minute" to "不到 1 分钟",
        "watch_minutes" to "%d 分钟",
        "watch_hours" to "%d 小时",
        "settings_signin" to "登录",
        "remember_password" to "记住此站密码并自动登录",
        "signin_title" to "登录到「%s」",
        "signin_hint" to "站点密码",
        "signin_help" to "输入站点密码；密码保险箱可以直接填充。",
        "signin_remember" to "记住并登录",
        "signin_once" to "仅本次登录",
        "signin_button" to "登录",
        "signin_failed" to "登录失败，请检查密码",
        "signin_saved" to "已记住，下次自动登录",
        "downloads" to "下载",
        "downloads_empty" to "还没有下载。在站点里下载的附件会出现在这里。",
        "download_started" to "已开始下载：%s",
        "download_queued" to "等待中",
        "download_running" to "正在下载",
        "download_done" to "已完成 · %s",
        "download_progress" to "%s / %s",
        "download_progress_unknown" to "已下载 %s",
        "download_failed_text" to "下载失败：%s",
        "download_cancelled" to "已取消",
        "download_open" to "打开",
        "download_share" to "分享",
        "download_cancel" to "取消",
        "download_retry" to "重试",
        "download_remove" to "移除",
        "download_no_viewer" to "没有可以打开此文件的应用。",
        "download_error_auth" to "登录已失效，请先登录站点",
        "download_error_network" to "网络中断",
        "download_error_tls" to "证书校验失败",
        "download_error_storage" to "无法写入存储",
        "download_error_interrupted" to "下载被中断",
        "download_error_origin" to "链接不在当前站点内，已拒绝",
        "download_error_http" to "站点返回 HTTP %d",
        "download_channel_name" to "文件下载",
        "download_channel_description" to "站点附件下载的进度和结果",
    )
    private val en = mapOf(
        "app_name" to "WebrPi",
        "site_switch" to "Switch site",
        "site_add" to "Add site",
        "site_manage" to "Manage sites",
        "site_rename" to "Rename",
        "site_remove" to "Remove",
        "site_current" to "Current site",
        "settings" to "Settings",
        "language" to "Language",
        "language_zh" to "中文",
        "language_en" to "English",
        "sites" to "Sites",
        "refresh" to "Refresh",
        "back" to "Back",
        "status_online" to "Connected",
        "status_checking" to "Connecting",
        "status_offline" to "Can’t connect",
        "cancel" to "Cancel",
        "save" to "Save",
        "done" to "Done",
        "remove" to "Remove",
        "site_add_title" to "Add site",
        "site_add_hint" to "https://example.com",
        "site_add_exists" to "This site is already in the list",
        "site_add_invalid" to "Enter an HTTPS site address",
        "site_add_full" to "The site list is full",
        "site_add_saved" to "Added",
        "site_none" to "No site yet",
        "crash_title" to "Internal error",
        "crash_copy" to "Copy",
        "crash_copied" to "Copied — send it to the developer",
        "site_none_text" to "Add an address to get started. Sites are yours to add and remove at any time.",
        "site_rename_title" to "Rename site",
        "site_rename_hint" to "Site name",
        "site_rename_empty" to "Leave blank to show the address",
        "site_name_too_long" to "Names are limited to %d characters",
        "site_remove_title" to "Remove site?",
        "site_remove_text" to "“%s” will be removed from the list. The current connection stays up and remote sessions are kept.",
        "site_switch_title" to "Switch to “%s”?",
        "site_switch_text" to "The page will be left and unsent drafts are discarded. Running tasks are not affected.",
        "action_switch" to "Switch",
        "storage_error" to "Couldn’t save, try again",
        "no_browser" to "No browser found",
        "open_external_title" to "Open in the browser?",
        "open_external_text" to "Target: %s\nYour sign-in is not passed to the browser.",
        "open_external_plain" to "Note: HTTP links are not encrypted.",
        "open_external" to "Open",
        "unsupported_link" to "Only HTTP/HTTPS pages can be opened in the system browser.",
        "error_blocked" to "Navigation to another site was blocked.",
        "error_load" to "Failed to load the page (%d)",
        "error_http" to "The site is unavailable (HTTP %d)",
        "error_tls" to "The site’s certificate failed verification, so the connection was stopped.",
        "error_hint" to "Check the connection and retry, or switch site.",
        "error_with_hint" to "%s\n%s",
        "no_picker" to "No system file picker found.",
        "site_saved_fail" to "Couldn’t save the site, nothing was switched.",
        "watch_title" to "Watching sessions",
        "watch_fresh" to "Just checked · you’ll be told when a session finishes, stops, or waits for you",
        "watch_late" to "Couldn’t check for %s; the system may be restricting the app in the background · you’ll be told when a session finishes, stops, or waits for you",
        "watch_waiting" to "Connecting to the node · you’ll be told when a session finishes, stops, or waits for you",
        "watch_under_minute" to "under a minute",
        "watch_minutes" to "%d minutes",
        "watch_hours" to "%d hours",
        "settings_signin" to "Sign-in",
        "remember_password" to "Remember this site's password and sign in automatically",
        "signin_title" to "Sign in to %s",
        "signin_hint" to "Site password",
        "signin_help" to "Enter the site password; the system password vault can fill it.",
        "signin_remember" to "Remember and sign in",
        "signin_once" to "Just this time",
        "signin_button" to "Sign in",
        "signin_failed" to "Sign-in failed — check the password",
        "signin_saved" to "Remembered — you'll be signed in automatically next time",
        "downloads" to "Downloads",
        "downloads_empty" to "Nothing downloaded yet. Attachments you download from the site appear here.",
        "download_started" to "Downloading %s",
        "download_queued" to "Waiting",
        "download_running" to "Downloading",
        "download_done" to "Done · %s",
        "download_progress" to "%s / %s",
        "download_progress_unknown" to "%s downloaded",
        "download_failed_text" to "Download failed: %s",
        "download_cancelled" to "Cancelled",
        "download_open" to "Open",
        "download_share" to "Share",
        "download_cancel" to "Cancel",
        "download_retry" to "Retry",
        "download_remove" to "Remove",
        "download_no_viewer" to "No app can open this file.",
        "download_error_auth" to "the site session expired — sign in again",
        "download_error_network" to "the connection was interrupted",
        "download_error_tls" to "the certificate could not be verified",
        "download_error_storage" to "the file could not be written",
        "download_error_interrupted" to "the download was interrupted",
        "download_error_origin" to "the link is not on the current site, so it was refused",
        "download_error_http" to "the site answered HTTP %d",
        "download_channel_name" to "File downloads",
        "download_channel_description" to "Progress and results of site attachment downloads",
    )

    operator fun get(language: String, key: String): String =
        (if (language == "en") en else zh)[key] ?: zh.getValue(key)

    /**
     * Looks a string up and fills its single placeholder: `%s` with the text
     * of [arg], `%d` with a whole number. The placeholder is left alone when
     * [arg] does not fit it, so a mistake shows up instead of an empty word.
     */
    fun format(language: String, key: String, vararg args: Any?): String {
        val text = this[language, key]
        if (args.isEmpty()) return text
        // %s takes the next argument; %d does too, but only for whole numbers.
        val out = StringBuilder()
        var rest = text
        for (arg in args) {
            val at = rest.indexOf('%')
            if (at < 0 || at == rest.lastIndex) break
            when (rest[at + 1]) {
                's' -> { out.append(rest, 0, at).append(arg); rest = rest.substring(at + 2) }
                'd' -> if (arg is Int) { out.append(rest, 0, at).append(arg); rest = rest.substring(at + 2) } else break
                else -> break
            }
        }
        return (out.toString() + rest)
    }

    /** Keys of each table, so a test can prove the two languages cover the same strings. */
    internal fun keys(language: String): Set<String> = (if (language == "en") en else zh).keys
}
