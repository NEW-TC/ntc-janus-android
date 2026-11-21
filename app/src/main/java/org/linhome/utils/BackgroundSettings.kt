package org.linhome.utils

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import org.linphone.mediastream.Log

/**
 * Помощник «Работа в фоне»: на прошивках с агрессивной экономией (Xiaomi/MIUI, Huawei/Honor, OPPO/Realme, Vivo и др.)
 * без автозапуска и разрешений «в фоне» push не будит приложение и звонок не показывается.
 * Диалог ведёт пользователя на нужные экраны настроек. Показывается один раз после настройки аккаунта и по кнопке
 * «Работа в фоне» на экране «Мой аккаунт».
 */
object BackgroundSettings {

    private const val PREFS = "ntc_background"
    private const val KEY_SHOWN = "dialog_shown"
    private const val KEY_BATTERY_ASKED = "battery_asked"

    // Цвета инструкций: что снять/выключить — красным, что включить — зелёным
    private val RED = 0xFFD32F2F.toInt()
    private val GREEN = 0xFF2E9E4F.toInt()

    private val manufacturer = Build.MANUFACTURER.lowercase()

    private val oemWithAutostart = listOf("xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme", "vivo", "iqoo", "meizu", "asus", "letv", "oneplus", "infinix", "tecno", "itel", "transsion")

    /** Нужен ли такой телефону автоматический показ диалога. */
    fun isRestrictiveOem(): Boolean = oemWithAutostart.any { manufacturer.contains(it) }

    /**
     * Что приложение может включить само (Android 6+): исключение из оптимизации батареи показывается системным
     * диалогом, поэтому спрашиваем один раз, как только настроен аккаунт. Остальное (автозапуск, «неиспользуемые»
     * приложения, RuStore) системного API не имеет — для этого диалог со списком экранов настроек.
     */
    fun promptOnce(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, 0)
        if (!prefs.getBoolean(KEY_BATTERY_ASKED, false) && !isBatteryExempt(activity)) {
            prefs.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
            requestBatteryExemption(activity)
        }
        if (!isRestrictiveOem()) return
        if (prefs.getBoolean(KEY_SHOWN, false)) return
        prefs.edit().putBoolean(KEY_SHOWN, true).apply()
        showDialog(activity)
    }

    /** Исключено ли приложение из оптимизации батареи (на Android 6+ иначе система «усыпляет» его в фоне). */
    fun isBatteryExempt(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
        return power.isIgnoringBatteryOptimizations(activity.packageName)
    }

    /** Системный диалог «Разрешить работу в фоне» (батарея «Без ограничений»). */
    fun requestBatteryExemption(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            activity.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))
            )
        } catch (e: Exception) {
            // Прошивка не показывает запрос — открываем общий список оптимизации
            Log.w("[Background Settings] системный запрос батареи не открылся, открываю список: $e")
            openFirst(activity, listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)))
        }
    }

    /** Состояние разрешений одной строкой — чтобы человек видел, что уже включено, а что нет. */
    private fun statusText(activity: Activity): String {
        val done = ArrayList<String>()
        val missing = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (granted) done.add("уведомления") else missing.add("уведомления")
        }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            done.add("микрофон") else missing.add("микрофон")
        if (isBatteryExempt(activity)) done.add("батарея без ограничений") else missing.add("батарея «Без ограничений»")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = activity.getSystemService(android.app.NotificationManager::class.java)
            if (nm != null && nm.canUseFullScreenIntent()) done.add("полноэкранные уведомления")
            else missing.add("полноэкранные уведомления")
        }
        val builder = StringBuilder()
        if (done.isNotEmpty()) builder.append("Уже включено: ").append(done.joinToString(", ")).append(".")
        if (missing.isNotEmpty()) {
            if (builder.isNotEmpty()) builder.append("\n")
            builder.append("Нужно включить: ").append(missing.joinToString(", ")).append(".")
        }
        return builder.toString()
    }

    fun showDialog(activity: Activity) {
        // Пункты: заголовок (что за настройка) и инструкция по строкам (что именно сделать), с отметкой «выполнено»
        val prefs = activity.getSharedPreferences(PREFS, 0)
        val entries = ArrayList<Entry>()
        if (!isBatteryExempt(activity))
            entries.add(Entry(null, "Разрешить работу в фоне",
                listOf(HintLine("Разрешить", GREEN, " работу в фоне — откроется системный запрос")),
                { requestBatteryExemption(activity) }))
        if (autostartIntents().isNotEmpty())
            entries.add(Entry("autostart", "Автозапуск и работа в фоне",
                when {
                    isHonor() -> listOf(
                        HintLine("Снять", RED, " «Управлять автоматически»"),
                        HintLine("Включить", GREEN, " «Автозапуск», «Косвенный запуск», «Работа в фоне»"))
                    isTranssion() -> listOf(HintLine("Включить", GREEN, " «НТК Привратник» в управлении автозапуском"))
                    else -> listOf(HintLine("Разрешить", GREEN, " автозапуск приложения"))
                },
                { openFirst(activity, autostartIntents()) }))
        // Honor: приостановка «неиспользуемых» приложений — только в карточке приложения, системного API нет
        if (isHonor())
            entries.add(Entry("unused", "Неиспользуемые приложения",
                listOf(HintLine("Выключить", RED, " «Управлять неиспользуемыми приложениями»")),
                { openFirst(activity, listOf(appDetails(activity))) }))
        if (isXiaomi())
            entries.add(Entry("miui_popups", "Всплывающие окна и экран блокировки",
                listOf(HintLine("Разрешить", GREEN, " для «НТК Привратник»")),
                { openFirst(activity, listOf(miuiPermissionEditor(activity))) }))
        if (isXiaomi()) {
            // MIUI: экран «Батарея» самого приложения (режим «Нет ограничений»); общий список оптимизации там пуст
            entries.add(Entry("miui_battery", "Батарея приложения",
                listOf(HintLine("Выбрать", GREEN, " «Нет ограничений»")),
                { openFirst(activity, listOf(miuiBattery(activity), appDetails(activity))) }))
        } else if (manufacturer.contains("samsung")) {
            entries.add(Entry("battery_mode", "Экономия батареи",
                listOf(HintLine("Выбрать", GREEN, " «Не ограничивать»")),
                { openFirst(activity, listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) }))
        }
        // На большинстве прошивок режим батареи приложения и микрофон переключаются на странице приложения
        entries.add(Entry("app_settings", "Настройки приложения",
            if (isXiaomi() || manufacturer.contains("samsung")) listOf(HintLine("Проверить", GREEN, " батарею и микрофон"))
            else listOf(HintLine("Батарея", GREEN, " → «Без ограничений»"), HintLine("Микрофон", GREEN, " → «Разрешить»")),
            { openFirst(activity, listOf(appDetails(activity))) }))

        // RuStore доставляет push-звонки: если система его выгружает, звонок не придёт даже при наших настройках
        if (isRestrictiveOem()) {
            entries.add(Entry("rustore", "RuStore",
                if (isHonor()) listOf(HintLine("Настроить", GREEN, " так же: «Настройки запуска» и «Неиспользуемые приложения»"))
                else listOf(HintLine("Включить", GREEN, " автозапуск и батарею «Без ограничений»")),
                {
                    val rustore = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:ru.vk.store"))
                    openFirst(activity, if (isXiaomi()) listOf(miuiBatteryFor(activity, "ru.vk.store", "RuStore"), rustore) else listOf(rustore))
                }))
        }

        // Шапка: пояснение компактное (со скроллом), чтобы пункты были видны
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val textSecondary = themeColor(activity, android.R.attr.textColorSecondary, 0xFF757575.toInt())
        val dividerColor = (textSecondary and 0x00FFFFFF) or 0x33000000

        val header = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(pad, pad, pad, (8 * density).toInt())
            addView(android.widget.TextView(activity).apply {
                text = "Работа в фоне"
                textSize = 20f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            addView(android.widget.TextView(activity).apply {
                text = statusText(activity) + "\n\nЧтобы звонки приходили, когда приложение закрыто, выполните пункты ниже и отметьте сделанное."
                textSize = 15f
                setPadding(0, (10 * density).toInt(), 0, 0)
                maxHeight = (activity.resources.displayMetrics.heightPixels * 0.28f).toInt()
                isVerticalScrollBarEnabled = true
                setMovementMethod(android.text.method.ScrollingMovementMethod.getInstance())
            })
        }

        // Пункты: заголовок полужирным, инструкция мельче (цветные слова «Снять»/«Включить») и отметка «выполнено»
        val list = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
        list.addView(divider(activity, dividerColor))
        entries.forEachIndexed { index, entry ->
            val row = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                setPadding(pad, (12 * density).toInt(), (12 * density).toInt(), (12 * density).toInt())
                isClickable = true
                isFocusable = true
                gravity = android.view.Gravity.CENTER_VERTICAL
                val ripple = android.util.TypedValue()
                if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true))
                    setBackgroundResource(ripple.resourceId)
            }
            val texts = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
            texts.addView(android.widget.TextView(activity).apply {
                text = entry.title
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            texts.addView(android.widget.TextView(activity).apply {
                text = hintText(entry)
                textSize = 13f
                setTextColor(textSecondary)
                setPadding(0, (2 * density).toInt(), 0, 0)
            })
            row.addView(texts, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (entry.key != null) {
                // Прошивочные настройки прочитать нельзя — отметку «выполнено» ставит пользователь
                row.addView(android.widget.CheckBox(activity).apply {
                    isChecked = prefs.getBoolean("done_" + entry.key, false)
                    setOnClickListener { view ->
                        prefs.edit().putBoolean("done_" + entry.key, (view as android.widget.CheckBox).isChecked).apply()
                    }
                })
            }
            // Диалог не закрываем: после возврата из настроек он останется открытым, последовательность видна
            row.setOnClickListener { entry.action() }
            list.addView(row)
            if (index < entries.size - 1) list.addView(divider(activity, dividerColor))
        }

        val scroll = android.widget.ScrollView(activity).apply { addView(list) }
        AlertDialog.Builder(activity)
            .setCustomTitle(header)
            .setView(scroll)
            .setNegativeButton("Закрыть", null)
            .show()
    }

    /** Тонкая линия-разделитель между пунктами. */
    private fun divider(activity: Activity, color: Int): android.view.View =
        android.view.View(activity).apply {
            setBackgroundColor(color)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                (1 * activity.resources.displayMetrics.density).toInt().coerceAtLeast(1)
            )
        }

    /** Инструкция пункта: каждое действие с новой строки, первое слово — цветом (Снять/Выключить — красным, Включить — зелёным). */
    private fun hintText(entry: Entry): CharSequence {
        val text = android.text.SpannableStringBuilder()
        entry.hint.forEachIndexed { index, line ->
            if (index > 0) text.append("\n")
            val start = text.length
            text.append(line.verb)
            text.setSpan(android.text.style.ForegroundColorSpan(line.color), start, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(line.rest)
        }
        return text
    }

    /** Цвет из темы активности; если атрибут не задан — запасной. */
    private fun themeColor(activity: Activity, attr: Int, fallback: Int): Int {
        val value = android.util.TypedValue()
        if (!activity.theme.resolveAttribute(attr, value, true)) return fallback
        return if (value.resourceId != 0) androidx.core.content.ContextCompat.getColor(activity, value.resourceId) else value.data
    }

    /** Пункт диалога: ключ для отметки «выполнено», заголовок, инструкция по строкам и действие. */
    private class Entry(val key: String?, val title: String, val hint: List<HintLine>, val action: () -> Unit)

    /** Строка инструкции: первое слово цветом (что сделать) и продолжение. */
    private class HintLine(val verb: String, val color: Int, val rest: String)

    private fun autostartIntents(): List<Intent> = when {
        manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco") -> listOf(
            component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
        )
        manufacturer.contains("honor") -> listOf(
            // MagicOS: «Запуск приложений» (если имена экранов не совпали, откроется общий экран батареи)
            component("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
        )
        manufacturer.contains("huawei") -> listOf(
            component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity")
        )
        manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") -> listOf(
            component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")
        )
        manufacturer.contains("infinix") || manufacturer.contains("tecno") || manufacturer.contains("itel") || manufacturer.contains("transsion") -> listOf(
            // HiOS/XOS: «Менеджер телефона» → «Управление автозапуском» (проверено на Infinix X6517, Android 12)
            component("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")
        )
        manufacturer.contains("vivo") || manufacturer.contains("iqoo") -> listOf(
            component("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
        )
        else -> emptyList()
    }

    private fun isTranssion() = manufacturer.contains("infinix") || manufacturer.contains("tecno") || manufacturer.contains("itel") || manufacturer.contains("transsion")

    private fun isHonor() = manufacturer.contains("honor")

    private fun isXiaomi() = manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || manufacturer.contains("poco")

    private fun miuiBattery(activity: Activity) =
        miuiBatteryFor(activity, activity.packageName, activity.applicationInfo.loadLabel(activity.packageManager).toString())

    private fun miuiBatteryFor(activity: Activity, pkg: String, label: String) =
        Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY")
            .putExtra("package_name", pkg)
            .putExtra("package_label", label)

    private fun component(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    private fun miuiPermissionEditor(activity: Activity) =
        Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", activity.packageName)

    private fun appDetails(activity: Activity) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))

    /** Открыть первый доступный экран из списка; если ни один не открылся, показать сведения о приложении. */
    private fun openFirst(activity: Activity, intents: List<Intent>) {
        for (intent in intents) {
            try {
                activity.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w("[Background Settings] не удалось открыть $intent: $e")
            }
        }
        try {
            activity.startActivity(appDetails(activity))
        } catch (e: Exception) {
            Log.e("[Background Settings] нет доступных экранов настроек: $e")
        }
    }
}
